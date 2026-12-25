package com.condoride.api.admin.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.ApprovalHandler.Approved;
import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.admin.infrastructure.ApprovalStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.admin.tables.records.ApprovalRequestsRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Requests, decisions and expiry of changes that need two people (payments document §11).
 *
 * <p>Every decision locks the request first and whatever the handler touches after it. Two people deciding at once
 * therefore take turns, and the second finds the request closed.
 */
@Service
public class ApprovalDesk implements Approvals {

	private static final int EXPIRY_BATCH = 200;

	private final ApprovalStore requests;

	private final ApprovalQueries queries;

	private final Map<String, ApprovalHandler> handlers;

	private final AuditTrail audit;

	private final ApprovalProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	ApprovalDesk(ApprovalStore requests, ApprovalQueries queries, List<ApprovalHandler> handlers, AuditTrail audit,
			ApprovalProperties properties, TransactionTemplate tx, Clock clock) {
		this.requests = requests;
		this.queries = queries;
		this.handlers = handlers.stream().collect(Collectors.toMap(ApprovalHandler::type, Function.identity()));
		this.audit = audit;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID request(NewRequest request) {
		handler(request.type());
		// The hourly job may not have closed an old request for the same target yet.
		expireOverdue();
		Instant now = now();
		ApprovalRequestsRecord row = new ApprovalRequestsRecord();
		row.setId(Ids.newId());
		row.setActionType(request.type());
		row.setTargetType(request.targetType());
		row.setTargetId(request.targetId());
		row.setPayload(requests.toJson(request.payload()));
		row.setSummary(requests.toJson(request.summary()));
		row.setReason(request.reason());
		row.setStatus(ApprovalStatus.PENDING.name());
		row.setRequestedBy(request.requestedBy());
		row.setRequestedAt(now);
		row.setExpiresAt(now.plus(properties.openFor()));
		row.setVersion(0);
		if (!requests.insert(row)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.approval.alreadyOpen");
		}
		audit.record(AuditEntry.staff(request.requestedBy(), "APPROVAL_REQUESTED", "APPROVAL", row.getId().toString())
			.after(auditView(row, ApprovalStatus.PENDING))
			.reason(request.reason()));
		return row.getId();
	}

	/** Carries the change out. If its handler refuses, nothing has changed and the request stays open. */
	public Approval approve(UUID staffId, UUID id, int version) {
		return tx.execute(status -> {
			ApprovalRequestsRecord request = lock(id);
			requireOther(staffId, request);
			requireOpen(request, version);
			@SuppressWarnings("unchecked")
			Map<String, Object> payload = requests.fromJson(request.getPayload(), Map.class);
			handler(request.getActionType()).execute(new Approved(id, request.getTargetId(), payload, request.getReason(),
					request.getRequestedBy(), staffId));
			return close(request, ApprovalStatus.EXECUTED, "APPROVAL_APPROVED", staffId, "FINANCE_APPROVER", null);
		});
	}

	public Approval reject(UUID staffId, UUID id, int version, String reason) {
		return tx.execute(status -> {
			ApprovalRequestsRecord request = lock(id);
			requireOther(staffId, request);
			requireOpen(request, version);
			return close(request, ApprovalStatus.REJECTED, "APPROVAL_REJECTED", staffId, "FINANCE_APPROVER", reason);
		});
	}

	/** Only by the person who asked. */
	public Approval withdraw(UUID staffId, UUID id, int version) {
		return tx.execute(status -> {
			ApprovalRequestsRecord request = lock(id);
			if (!request.getRequestedBy().equals(staffId)) {
				throw new ApiException(ErrorCode.NOT_OWNER, "problem.approval.notRequester");
			}
			requireOpen(request, version);
			return close(request, ApprovalStatus.WITHDRAWN, "APPROVAL_WITHDRAWN", staffId, "FINANCE_OFFICER", null);
		});
	}

	/** Gives up requests that nobody decided in time. @return how many, at most one batch */
	@Transactional
	public int expireOverdue() {
		Instant now = now();
		List<ApprovalRequestsRecord> overdue = requests.lockOverdue(now, EXPIRY_BATCH);
		for (ApprovalRequestsRecord request : overdue) {
			requests.close(request.getId(), ApprovalStatus.EXPIRED, null, null, now);
			audit.record(AuditEntry.system("APPROVAL_EXPIRED", "APPROVAL", request.getId().toString())
				.before(auditView(request, ApprovalStatus.PENDING))
				.after(auditView(request, ApprovalStatus.EXPIRED)));
		}
		return overdue.size();
	}

	private Approval close(ApprovalRequestsRecord request, ApprovalStatus to, String action, UUID staffId, String role,
			String reason) {
		requests.close(request.getId(), to, staffId, reason, now());
		audit.record(AuditEntry.staff(staffId, action, "APPROVAL", request.getId().toString())
			.role(role)
			.before(auditView(request, ApprovalStatus.PENDING))
			.after(auditView(request, to))
			.reason(reason));
		return queries.get(staffId, request.getId());
	}

	private ApprovalRequestsRecord lock(UUID id) {
		return requests.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** Whatever roles somebody holds, their own request is for somebody else to decide. */
	private static void requireOther(UUID staffId, ApprovalRequestsRecord request) {
		if (request.getRequestedBy().equals(staffId)) {
			throw new ApiException(ErrorCode.OWN_REQUEST);
		}
	}

	private void requireOpen(ApprovalRequestsRecord request, int version) {
		if (!ApprovalStatus.PENDING.name().equals(request.getStatus())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.approval.closed");
		}
		if (!request.getExpiresAt().isAfter(now())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.approval.expired");
		}
		if (request.getVersion() != version) {
			throw new ApiException(ErrorCode.PRECONDITION_FAILED);
		}
	}

	private ApprovalHandler handler(String type) {
		ApprovalHandler handler = handlers.get(type);
		if (handler == null) {
			throw new IllegalStateException("no approval handler for " + type);
		}
		return handler;
	}

	/** Without the details: they can hold a bank reference, and the request itself keeps them. */
	private static Map<String, Object> auditView(ApprovalRequestsRecord request, ApprovalStatus status) {
		return Map.of("type", request.getActionType(), "targetType", request.getTargetType(), "targetId",
				request.getTargetId(), "status", status);
	}

	/** In the microseconds that PostgreSQL stores. */
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
