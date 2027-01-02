package com.condoride.api.settlement.application.finance;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.ApprovalQueries;
import com.condoride.api.admin.application.ApprovalViews.StaffReference;
import com.condoride.api.admin.application.Approvals;
import com.condoride.api.admin.application.Approvals.NewRequest;
import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.admin.application.StaffNames;
import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.booking.application.FollowedTrips.Trip;
import com.condoride.api.booking.application.RideRoutes;
import com.condoride.api.booking.application.RideRoutes.RouteName;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Reachable;
import com.condoride.api.payment.application.Refunds;
import com.condoride.api.payment.application.Refunds.Only;
import com.condoride.api.payment.application.Refunds.Owed;
import com.condoride.api.payment.application.Refunds.Position;
import com.condoride.api.payment.application.Refunds.Totals;
import com.condoride.api.payment.application.Refunds.Transfer;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.settlement.application.SentRefunds;
import com.condoride.api.settlement.application.finance.FinanceCommands.SentRefundRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.TransferMethod;
import com.condoride.api.settlement.application.finance.FinanceViews.EvidenceLink;
import com.condoride.api.settlement.application.finance.RefundViews.AdminRefund;
import com.condoride.api.settlement.application.finance.RefundViews.RefundBooking;
import com.condoride.api.settlement.application.finance.RefundViews.RefundContact;
import com.condoride.api.settlement.application.finance.RefundViews.RefundFilter;
import com.condoride.api.settlement.application.finance.RefundViews.RefundPassenger;
import com.condoride.api.settlement.application.finance.RefundViews.RefundPayment;
import com.condoride.api.settlement.application.finance.RefundViews.RefundState;
import com.condoride.api.settlement.application.finance.RefundViews.RefundSummary;
import com.condoride.api.settlement.application.finance.RefundViews.SentRefund;
import com.condoride.api.settlement.application.finance.TransferEvidence.CheckedFile;
import com.condoride.api.settlement.infrastructure.finance.EvidenceStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Money that finance staff send back to passengers (payments document §6.9). They send it at the bank or the provider
 * and record it here with the receipt: one person alone up to a limit, above it a finance approver looks at it first.
 */
@Service
public class RefundDesk {

	private static final String TARGET = FinancePayload.TARGET_REFUND;

	private final Refunds refunds;

	private final SentRefunds sentRefunds;

	private final FollowedTrips trips;

	private final RideRoutes rideRoutes;

	private final AccountDirectory accounts;

	private final StaffNames staffNames;

	private final Approvals approvals;

	private final ApprovalQueries queries;

	private final TransferEvidence evidence;

	private final EvidenceStore evidenceStore;

	private final AuditTrail audit;

	private final FinanceProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	RefundDesk(Refunds refunds, SentRefunds sentRefunds, FollowedTrips trips, RideRoutes rideRoutes,
			AccountDirectory accounts, StaffNames staffNames, Approvals approvals, ApprovalQueries queries,
			TransferEvidence evidence, EvidenceStore evidenceStore, AuditTrail audit, FinanceProperties properties,
			TransactionTemplate tx, Clock clock) {
		this.refunds = refunds;
		this.sentRefunds = sentRefunds;
		this.trips = trips;
		this.rideRoutes = rideRoutes;
		this.accounts = accounts;
		this.staffNames = staffNames;
		this.approvals = approvals;
		this.queries = queries;
		this.evidence = evidence;
		this.evidenceStore = evidenceStore;
		this.audit = audit;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
	}

	public RefundSummary summary() {
		Totals waiting = refunds.waiting();
		Totals sent = refunds.sentSince(FinanceReads.startOfMonth(clock));
		return new RefundSummary(waiting.count(), waiting.amount(), waiting.oldest(), sent.count(), sent.amount(),
				aloneUpTo());
	}

	/**
	 * To be sent: who waits longest comes first. Sent: the latest first.
	 *
	 * @param query a booking code, or at least the last 4 digits of the phone number
	 */
	public CursorPage<AdminRefund> list(RefundFilter filter, String query, String cursor, Integer requestedLimit) {
		int limit = Cursors.limit(requestedLimit);
		Position after = position(cursor);
		Only only = query == null || query.isBlank() ? null
				: new Only(accounts.findByPhoneEnding(query.strip()),
						trips.byCode(query).map(Trip::bookingId).map(Set::of).orElse(Set.of()));
		if (only != null && only.payerIds().isEmpty() && only.subjectIds().isEmpty()) {
			return CursorPage.last(List.of());
		}
		boolean sent = filter == RefundFilter.SENT;
		List<Owed> rows = refunds.list(sent, only, after, limit + 1);
		List<Owed> page = rows.subList(0, Math.min(limit, rows.size()));
		if (rows.size() <= limit) {
			return CursorPage.last(views(page));
		}
		Owed last = page.getLast();
		return new CursorPage<>(views(page),
				Cursors.encode((sent ? last.sentAt() : last.owedSince()).toString(), last.id().toString()));
	}

	public AdminRefund get(UUID id) {
		return views(List.of(find(id))).getFirst();
	}

	/** To ask the passenger where the money should go, when it cannot go to the account that paid. */
	@Transactional
	public RefundContact contact(UUID staffId, String role, UUID id) {
		Owed refund = find(id);
		String phone = accounts.reachable(Set.of(refund.payerId())).get(refund.payerId()).phoneE164();
		if (phone == null) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		audit.record(AuditEntry.staff(staffId, "REFUND_CONTACT_VIEWED", TARGET, id.toString()).role(role));
		return new RefundContact(phone);
	}

	/** The receipt of one that was sent. */
	public EvidenceLink evidence(UUID staffId, String role, UUID id) {
		Owed refund = find(id);
		if (refund.transfer() == null) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		return evidence.viewOfRefund(staffId, role, id, refund.transfer().approvalId());
	}

	/** Somebody has sent the money. Done at once, or asked of a finance approver when it is a large amount. */
	public AdminRefund sent(UUID staffId, String role, UUID id, SentRefundRequest request) {
		Owed refund = find(id);
		requireToSend(refund);
		String method = request.method().name();
		String reference = validate(refund, request);
		// Asked again under the lock; here it saves the officer the wait for the file check.
		requireUnused(method, reference);
		CheckedFile file = evidence.check(staffId, request.evidenceId());
		boolean done = false;
		try {
			tx.executeWithoutResult(status -> {
				evidenceStore.lockReference(method, reference);
				requireUnused(method, reference);
				if (refund.amount().isGreaterThan(aloneUpTo())) {
					requireToSend(find(id));
					evidence.attach(file, ask(staffId, refund, request, reference));
					return;
				}
				sentRefunds.sent(id, new Transfer(method, reference, request.sentOn(), staffId, null));
				evidence.attachToRefund(file, id);
				audit.record(AuditEntry.staff(staffId, "REFUND_SENT", TARGET, id.toString())
					.role(role)
					.after(Map.of("amount", refund.amount(), "method", method, "sentOn", request.sentOn())));
			});
			done = true;
		}
		finally {
			if (!done) {
				evidence.discard(file);
			}
		}
		return get(id);
	}

	private UUID ask(UUID staffId, Owed refund, SentRefundRequest request, String reference) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put(FinancePayload.METHOD, request.method().name());
		payload.put(FinancePayload.REFERENCE, reference);
		payload.put(FinancePayload.SENT_ON, request.sentOn().toString());
		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("amount", refund.amount());
		summary.put("method", request.method().name());
		summary.put("reference", reference);
		summary.put("paidOn", request.sentOn());
		summary.put("evidenceUrlAvailable", true);
		summary.put("bookingCode", trips.find(refund.subjectId()).orElseThrow().code());
		return approvals.request(new NewRequest(FinancePayload.REFUND_SENT, TARGET, refund.id().toString(), payload,
				summary, request.method() == TransferMethod.TELEBIRR ? "Sent back by telebirr"
						: "Sent back by bank transfer",
				staffId));
	}

	private String validate(Owed refund, SentRefundRequest request) {
		FieldErrors errors = new FieldErrors();
		String reference = TransferReference.normalise(errors, request.reference());
		LocalDate today = LocalDate.now(clock.withZone(TimeConfig.ADDIS_ABABA));
		LocalDate owedOn = refund.owedSince().atZone(TimeConfig.ADDIS_ABABA).toLocalDate();
		if (request.sentOn().isAfter(today) || request.sentOn().isBefore(owedOn)) {
			errors.add("sentOn", "must be from " + owedOn + " to today");
		}
		errors.throwIfAny();
		return reference;
	}

	private void requireUnused(String method, String reference) {
		if (refunds.transferUsed(method, reference) || queries.openOrExecuted(FinancePayload.REFUND_SENT,
				Map.of(FinancePayload.METHOD, method, FinancePayload.REFERENCE, reference))) {
			throw new ApiException(ErrorCode.REFERENCE_ALREADY_USED);
		}
	}

	private static void requireToSend(Owed refund) {
		if (refund.transfer() != null) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.finance.refundSent");
		}
	}

	private Owed find(UUID id) {
		return refunds.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private Money aloneUpTo() {
		return Money.etb(properties.refundAloneUpToMinor());
	}

	private List<AdminRefund> views(List<Owed> rows) {
		if (rows.isEmpty()) {
			return List.of();
		}
		Map<UUID, Trip> bookings = trips.findAll(ids(rows.stream().map(Owed::subjectId).toList()));
		Map<UUID, RouteName> routes = rideRoutes.of(ids(bookings.values().stream().map(Trip::rideId).toList()));
		Map<UUID, Reachable> people = accounts.reachable(ids(rows.stream().map(Owed::payerId).toList()));
		Map<UUID, String> staff = staffNames.fullNames(ids(rows.stream()
			.map(Owed::transfer)
			.filter(Objects::nonNull)
			.map(Transfer::recordedBy)
			.toList()));
		Map<String, UUID> open = queries.openAbout(TARGET, rows.stream().map(row -> row.id().toString()).toList());
		return rows.stream().map(row -> {
			Trip trip = bookings.get(row.subjectId());
			Reachable person = people.get(row.payerId());
			UUID approval = open.get(row.id().toString());
			return new AdminRefund(row.id(), state(row, approval),
					new RefundPassenger(row.payerId(), person.fullName(), person.phoneMasked()), row.amount(),
					row.reason(), row.owedSince(),
					new RefundBooking(trip.bookingId(), trip.code(), routes.get(trip.rideId()).code(), trip.pickupAt()),
					new RefundPayment(row.payment().amount(), row.payment().at(), row.payment().provider(),
							row.payment().reference(), row.payment().providerReference()),
					row.amount().isGreaterThan(aloneUpTo()), approval, sent(row, staff));
		}).toList();
	}

	private static RefundState state(Owed refund, UUID approval) {
		if (refund.transfer() != null) {
			return RefundState.SENT;
		}
		return approval == null ? RefundState.TO_SEND : RefundState.WAITS_FOR_APPROVAL;
	}

	private static SentRefund sent(Owed refund, Map<UUID, String> staff) {
		Transfer transfer = refund.transfer();
		return transfer == null ? null
				: new SentRefund(TransferMethod.valueOf(transfer.method()), transfer.reference(), transfer.sentOn(),
						new StaffReference(transfer.recordedBy(), staff.getOrDefault(transfer.recordedBy(), "")),
						refund.sentAt());
	}

	private static Set<UUID> ids(Collection<UUID> ids) {
		return ids.stream().collect(Collectors.toSet());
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
