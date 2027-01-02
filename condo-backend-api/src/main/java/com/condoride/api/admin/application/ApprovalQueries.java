package com.condoride.api.admin.application;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.admin.application.ApprovalViews.ApprovalDetails;
import com.condoride.api.admin.application.ApprovalViews.ApprovalTarget;
import com.condoride.api.admin.application.ApprovalViews.StaffReference;
import com.condoride.api.admin.infrastructure.ApprovalStore;
import com.condoride.api.admin.infrastructure.ApprovalStore.Position;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.admin.tables.records.ApprovalRequestsRecord;

import org.springframework.stereotype.Service;

/** Approval requests as staff see them. {@code viewer} is the staff member who asks. */
@Service
public class ApprovalQueries {

	private final ApprovalStore requests;

	private final StaffNames staffNames;

	private final Map<String, ApprovalTargets> targets;

	ApprovalQueries(ApprovalStore requests, StaffNames staffNames, List<ApprovalTargets> targets) {
		this.requests = requests;
		this.staffNames = staffNames;
		this.targets = targets.stream().collect(Collectors.toMap(ApprovalTargets::targetType, Function.identity()));
	}

	public Approval get(UUID viewer, UUID id) {
		return requests.find(id)
			.map(request -> views(viewer, List.of(request)).getFirst())
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** Newest first; {@code DECIDED} by the time of the decision. */
	public CursorPage<Approval> list(UUID viewer, ApprovalFilter filter, String type, String targetId, String cursor,
			Integer requestedLimit) {
		int limit = Cursors.limit(requestedLimit);
		List<ApprovalRequestsRecord> rows = requests.list(filter, type, targetId, position(cursor), limit + 1);
		List<ApprovalRequestsRecord> page = rows.subList(0, Math.min(limit, rows.size()));
		List<Approval> items = views(viewer, page);
		if (rows.size() <= limit) {
			return CursorPage.last(items);
		}
		ApprovalRequestsRecord last = page.getLast();
		Instant at = filter == ApprovalFilter.DECIDED ? last.getDecidedAt() : last.getRequestedAt();
		return new CursorPage<>(items, Cursors.encode(at.toString(), last.getId().toString()));
	}

	/** Open requests with this member in their payload, whatever their target; oldest first. */
	public List<Approval> open(UUID viewer, String payloadMember, String value) {
		return views(viewer, requests.open(payloadMember, value));
	}

	/** Open requests about these targets: the request id by target id. */
	public Map<String, UUID> openAbout(String targetType, Collection<String> targetIds) {
		return targetIds.isEmpty() ? Map.of() : requests.openAbout(targetType, targetIds);
	}

	/** Whether a request with these payload members is open or was carried out. Takes no lock. */
	public boolean openOrExecuted(String type, Map<String, String> payloadMembers) {
		return requests.openOrExecuted(type, payloadMembers);
	}

	/** By request id; unknown ids are left out. */
	public Map<UUID, ApprovalDetails> details(Collection<UUID> ids) {
		return requests.findAll(ids).stream().collect(Collectors.toMap(ApprovalRequestsRecord::getId, this::details));
	}

	public int countPending() {
		return requests.countPending();
	}

	private List<Approval> views(UUID viewer, List<ApprovalRequestsRecord> rows) {
		Map<UUID, String> names = staffNames.fullNames(rows.stream()
			.flatMap(row -> Stream.of(row.getRequestedBy(), row.getDecidedBy()))
			.filter(Objects::nonNull)
			.collect(Collectors.toSet()));
		Map<String, Map<String, String>> labels = labels(rows);
		return rows.stream()
			.map(row -> new Approval(row.getId(), row.getActionType(), ApprovalStatus.valueOf(row.getStatus()),
					new ApprovalTarget(row.getTargetType(), row.getTargetId(),
							labels.get(row.getTargetType()).getOrDefault(row.getTargetId(), row.getTargetId())),
					details(row), row.getReason(), staff(row.getRequestedBy(), names), row.getRequestedAt(),
					row.getExpiresAt(), staff(row.getDecidedBy(), names), row.getDecidedAt(), row.getDecisionReason(),
					row.getVersion(), row.getRequestedBy().equals(viewer)))
			.toList();
	}

	private Map<String, Map<String, String>> labels(List<ApprovalRequestsRecord> rows) {
		Map<String, Set<String>> ids = rows.stream()
			.collect(Collectors.groupingBy(ApprovalRequestsRecord::getTargetType,
					Collectors.mapping(ApprovalRequestsRecord::getTargetId, Collectors.toSet())));
		Map<String, Map<String, String>> labels = new HashMap<>();
		ids.forEach((type, targetIds) -> labels.put(type,
				targets.containsKey(type) ? targets.get(type).labels(targetIds) : Map.of()));
		return labels;
	}

	private ApprovalDetails details(ApprovalRequestsRecord row) {
		return requests.fromJson(row.getSummary(), ApprovalDetails.class);
	}

	private static StaffReference staff(UUID id, Map<UUID, String> names) {
		return id == null ? null : new StaffReference(id, names.getOrDefault(id, ""));
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeParseException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

}
