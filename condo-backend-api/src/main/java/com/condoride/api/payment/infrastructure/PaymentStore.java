package com.condoride.api.payment.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.payment.application.PaymentCodes.RefundReason;
import com.condoride.api.payment.application.Refunds.Only;
import com.condoride.api.payment.application.Refunds.Owed;
import com.condoride.api.payment.application.Refunds.Payment;
import com.condoride.api.payment.application.Refunds.Position;
import com.condoride.api.payment.application.Refunds.Refund;
import com.condoride.api.payment.application.Refunds.Totals;
import com.condoride.api.payment.application.Refunds.Transfer;
import com.condoride.api.platform.money.Money;
import com.condoride.jooq.payment.tables.records.PaymentIntentsRecord;
import com.condoride.jooq.payment.tables.records.ProviderEventsRecord;
import com.condoride.jooq.payment.tables.records.ReconciliationExceptionsRecord;
import com.condoride.jooq.payment.tables.records.RefundsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.SelectConditionStep;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.payment.Tables.PAYMENT_INTENTS;
import static com.condoride.jooq.payment.Tables.PAYMENT_INTENT_TARGETS;
import static com.condoride.jooq.payment.Tables.PROVIDER_EVENTS;
import static com.condoride.jooq.payment.Tables.RECONCILIATION_EXCEPTIONS;
import static com.condoride.jooq.payment.Tables.REFUNDS;

@Repository
public class PaymentStore {

	private static final String LIABILITY = "COMMISSION_LIABILITY";

	private static final Condition LIVE = PAYMENT_INTENTS.STATUS.in(DSL.inline("CREATED"), DSL.inline("PENDING"));

	private static final Condition WAITING = REFUNDS.STATUS.eq(DSL.inline("MANUAL_PENDING"));

	private static final Condition SENT = REFUNDS.STATUS.eq(DSL.inline("SUCCEEDED"));

	private final DSLContext db;

	PaymentStore(DSLContext db) {
		this.db = db;
	}

	public void insert(PaymentIntentsRecord payment, Collection<UUID> targets) {
		db.insertInto(PAYMENT_INTENTS).set(payment).execute();
		targets.forEach(target -> db.insertInto(PAYMENT_INTENT_TARGETS)
			.set(PAYMENT_INTENT_TARGETS.PAYMENT_INTENT_ID, payment.getId())
			.set(PAYMENT_INTENT_TARGETS.TARGET_TYPE, LIABILITY)
			.set(PAYMENT_INTENT_TARGETS.TARGET_ID, target)
			.execute());
	}

	/** Only the columns that were set. */
	public void update(PaymentIntentsRecord payment) {
		db.update(PAYMENT_INTENTS).set(payment).where(PAYMENT_INTENTS.ID.eq(payment.getId())).execute();
	}

	public Optional<PaymentIntentsRecord> find(UUID id, UUID payerId) {
		return db.selectFrom(PAYMENT_INTENTS)
			.where(PAYMENT_INTENTS.ID.eq(id))
			.and(PAYMENT_INTENTS.PAYER_USER_ID.eq(payerId))
			.fetchOptional();
	}

	public PaymentIntentsRecord lock(UUID id) {
		return db.selectFrom(PAYMENT_INTENTS).where(PAYMENT_INTENTS.ID.eq(id)).forUpdate().fetchSingle();
	}

	/** @param subjectId the booking, or {@code null} */
	public Optional<PaymentIntentsRecord> lockLive(UUID payerId, String purpose, UUID subjectId) {
		return db.selectFrom(PAYMENT_INTENTS)
			.where(PAYMENT_INTENTS.PAYER_USER_ID.eq(payerId))
			.and(PAYMENT_INTENTS.PURPOSE.eq(purpose))
			.and(PAYMENT_INTENTS.SUBJECT_ID.isNotDistinctFrom(subjectId))
			.and(LIVE)
			.forUpdate()
			.fetchOptional();
	}

	public boolean hasLive(UUID payerId, Instant now) {
		return db.fetchExists(PAYMENT_INTENTS,
				PAYMENT_INTENTS.PAYER_USER_ID.eq(payerId).and(LIVE).and(PAYMENT_INTENTS.EXPIRES_AT.gt(now)));
	}

	public List<PaymentIntentsRecord> ofPayer(UUID payerId) {
		return db.selectFrom(PAYMENT_INTENTS)
			.where(PAYMENT_INTENTS.PAYER_USER_ID.eq(payerId))
			.orderBy(PAYMENT_INTENTS.CREATED_AT.desc(), PAYMENT_INTENTS.ID.desc())
			.fetch();
	}

	public Set<UUID> targets(UUID paymentId) {
		return db.select(PAYMENT_INTENT_TARGETS.TARGET_ID)
			.from(PAYMENT_INTENT_TARGETS)
			.where(PAYMENT_INTENT_TARGETS.PAYMENT_INTENT_ID.eq(paymentId))
			.fetchSet(PAYMENT_INTENT_TARGETS.TARGET_ID);
	}

	// ------------------------------------------------------------------------------------------------ checks

	/**
	 * The longest due, out of reach for the others until the lease ends. As it was before the claim.
	 *
	 * @param only this payment, or {@code null} for any
	 */
	public Optional<PaymentIntentsRecord> claimDue(UUID only, Instant now, Instant leaseEnd) {
		Optional<PaymentIntentsRecord> due = db.selectFrom(PAYMENT_INTENTS)
			.where(PAYMENT_INTENTS.NEXT_CHECK_AT.le(now))
			.and(only == null ? DSL.noCondition() : PAYMENT_INTENTS.ID.eq(only))
			.orderBy(PAYMENT_INTENTS.NEXT_CHECK_AT)
			.limit(1)
			.forUpdate()
			.skipLocked()
			.fetchOptional();
		due.ifPresent(payment -> db.update(PAYMENT_INTENTS)
			.set(PAYMENT_INTENTS.NEXT_CHECK_AT, leaseEnd)
			.set(PAYMENT_INTENTS.CHECKED_AT, now)
			.set(PAYMENT_INTENTS.NOTIFIED, false)
			.where(PAYMENT_INTENTS.ID.eq(payment.getId()))
			.execute());
		return due;
	}

	/** Makes the next check come now. @return whether it did; not when one was made after {@code notSince} */
	public boolean hurry(UUID id, Instant now, Instant notSince) {
		return db.update(PAYMENT_INTENTS)
			.set(PAYMENT_INTENTS.NEXT_CHECK_AT, now)
			.where(PAYMENT_INTENTS.ID.eq(id))
			.and(PAYMENT_INTENTS.NEXT_CHECK_AT.gt(now))
			.and(PAYMENT_INTENTS.CHECKED_AT.le(notSince))
			.execute() == 1;
	}

	/** Also a payment that is not asked about any more, unless it is settled. @return its id, if there is one */
	public Optional<UUID> notified(String provider, String reference, Instant now) {
		db.update(PAYMENT_INTENTS)
			.set(PAYMENT_INTENTS.NEXT_CHECK_AT, now)
			.set(PAYMENT_INTENTS.NOTIFIED, true)
			.where(PAYMENT_INTENTS.PROVIDER.eq(provider))
			.and(PAYMENT_INTENTS.REFERENCE.eq(reference))
			.and(PAYMENT_INTENTS.STATUS.notIn("SUCCEEDED", "UNDER_REVIEW"))
			.execute();
		return db.select(PAYMENT_INTENTS.ID)
			.from(PAYMENT_INTENTS)
			.where(PAYMENT_INTENTS.PROVIDER.eq(provider))
			.and(PAYMENT_INTENTS.REFERENCE.eq(reference))
			.fetchOptional(PAYMENT_INTENTS.ID);
	}

	// ------------------------------------------------------------------------------------------------ refunds

	public void insert(RefundsRecord refund) {
		db.insertInto(REFUNDS).set(refund).execute();
	}

	/** In santim: everything that goes back of this payment, sent or not. */
	public long refunded(UUID paymentId) {
		return db.select(DSL.coalesce(DSL.sum(REFUNDS.AMOUNT_MINOR), 0))
			.from(REFUNDS)
			.where(REFUNDS.PAYMENT_INTENT_ID.eq(paymentId))
			.fetchSingle(0, long.class);
	}

	public Map<UUID, Refund> refundsOf(Collection<UUID> subjectIds) {
		return db
			.select(PAYMENT_INTENTS.SUBJECT_ID, PAYMENT_INTENTS.CURRENCY, DSL.sum(REFUNDS.AMOUNT_MINOR),
					DSL.boolAnd(REFUNDS.STATUS.eq("SUCCEEDED")))
			.from(REFUNDS)
			.join(PAYMENT_INTENTS)
			.on(PAYMENT_INTENTS.ID.eq(REFUNDS.PAYMENT_INTENT_ID))
			.where(PAYMENT_INTENTS.SUBJECT_ID.eq(DSL.any(subjectIds.toArray(UUID[]::new))))
			.groupBy(PAYMENT_INTENTS.SUBJECT_ID, PAYMENT_INTENTS.CURRENCY)
			.fetchMap(PAYMENT_INTENTS.SUBJECT_ID,
					row -> new Refund(new Money(row.value3().longValueExact(), row.value2()), row.value4()));
	}

	public List<RefundsRecord> refundsTo(UUID payerId) {
		return db.select(REFUNDS.fields())
			.from(REFUNDS)
			.join(PAYMENT_INTENTS)
			.on(PAYMENT_INTENTS.ID.eq(REFUNDS.PAYMENT_INTENT_ID))
			.where(PAYMENT_INTENTS.PAYER_USER_ID.eq(payerId))
			.orderBy(REFUNDS.CREATED_AT.desc(), REFUNDS.ID.desc())
			.fetchInto(REFUNDS);
	}

	public PaymentIntentsRecord payment(UUID id) {
		return db.selectFrom(PAYMENT_INTENTS).where(PAYMENT_INTENTS.ID.eq(id)).fetchSingle();
	}

	public Optional<RefundsRecord> lockRefund(UUID id) {
		return db.selectFrom(REFUNDS).where(REFUNDS.ID.eq(id)).forUpdate().fetchOptional();
	}

	/** Only the columns that were set. */
	public void update(RefundsRecord refund) {
		db.update(REFUNDS).set(refund).where(REFUNDS.ID.eq(refund.getId())).execute();
	}

	public boolean refundTransferUsed(String method, String reference) {
		return db.fetchExists(REFUNDS, REFUNDS.METHOD.eq(method).and(REFUNDS.REFERENCE.eq(reference)));
	}

	public List<Owed> refunds(Collection<UUID> ids) {
		return owed(REFUNDS.ID.eq(DSL.any(ids.toArray(UUID[]::new)))).fetch(PaymentStore::owed);
	}

	/** Waiting ones oldest first, sent ones newest first. */
	public List<Owed> refunds(boolean sent, Only only, Position after, int limit) {
		Condition wanted = sent ? SENT : WAITING;
		if (only != null) {
			wanted = wanted.and(PAYMENT_INTENTS.PAYER_USER_ID.eq(DSL.any(only.payerIds().toArray(UUID[]::new)))
				.or(PAYMENT_INTENTS.SUBJECT_ID.eq(DSL.any(only.subjectIds().toArray(UUID[]::new)))));
		}
		if (after != null) {
			wanted = wanted.and(sent ? DSL.row(REFUNDS.COMPLETED_AT, REFUNDS.ID).lt(after.at(), after.id())
					: DSL.row(REFUNDS.CREATED_AT, REFUNDS.ID).gt(after.at(), after.id()));
		}
		return owed(wanted)
			.orderBy(sent ? List.of(REFUNDS.COMPLETED_AT.desc(), REFUNDS.ID.desc())
					: List.of(REFUNDS.CREATED_AT.asc(), REFUNDS.ID.asc()))
			.limit(limit)
			.fetch(PaymentStore::owed);
	}

	private SelectConditionStep<Record> owed(Condition wanted) {
		return db.select(REFUNDS.fields())
			.select(PAYMENT_INTENTS.fields())
			.from(REFUNDS)
			.join(PAYMENT_INTENTS)
			.on(PAYMENT_INTENTS.ID.eq(REFUNDS.PAYMENT_INTENT_ID))
			.where(wanted);
	}

	private static Owed owed(Record row) {
		RefundsRecord refund = row.into(REFUNDS);
		PaymentIntentsRecord payment = row.into(PAYMENT_INTENTS);
		return new Owed(refund.getId(), payment.getPayerUserId(), payment.getSubjectId(),
				new Money(refund.getAmountMinor(), refund.getCurrency()), RefundReason.valueOf(refund.getReason()),
				refund.getCreatedAt(),
				new Payment(new Money(payment.getAmountMinor(), payment.getCurrency()), payment.getVerifiedAt(),
						Provider.valueOf(payment.getProvider()), payment.getReference(), payment.getProviderReference()),
				refund.getMethod() == null ? null
						: new Transfer(refund.getMethod(), refund.getReference(), refund.getSentOn(),
								refund.getRecordedBy(), refund.getApprovalId()),
				refund.getCompletedAt());
	}

	public Totals refundsWaiting() {
		return totals(WAITING);
	}

	public Totals refundsSentSince(Instant from) {
		return totals(SENT.and(REFUNDS.COMPLETED_AT.ge(from)));
	}

	private Totals totals(Condition wanted) {
		return db
			.select(DSL.count(), DSL.coalesce(DSL.sum(REFUNDS.AMOUNT_MINOR), 0), DSL.min(REFUNDS.CREATED_AT))
			.from(REFUNDS)
			.where(wanted)
			.fetchSingle(row -> new Totals(row.value1(), Money.etb(row.get(1, long.class)), row.value3()));
	}

	public boolean hasWaitingRefund(UUID payerId) {
		return db.fetchExists(db.selectOne()
			.from(REFUNDS)
			.join(PAYMENT_INTENTS)
			.on(PAYMENT_INTENTS.ID.eq(REFUNDS.PAYMENT_INTENT_ID))
			.where(PAYMENT_INTENTS.PAYER_USER_ID.eq(payerId))
			.and(WAITING));
	}

	public int countWaitingRefunds() {
		return db.fetchCount(REFUNDS, WAITING);
	}

	// ------------------------------------------------------------------------------------------------ providers

	/** @return {@code false} when the same one came before */
	public boolean insert(ProviderEventsRecord event) {
		return db.insertInto(PROVIDER_EVENTS).set(event).onConflictDoNothing().execute() == 1;
	}

	/** @return {@code false} when it is known already */
	public boolean insert(ReconciliationExceptionsRecord exception) {
		return db.insertInto(RECONCILIATION_EXCEPTIONS).set(exception).onConflictDoNothing().execute() == 1;
	}

	public int countOpenExceptions() {
		return db.fetchCount(RECONCILIATION_EXCEPTIONS,
				RECONCILIATION_EXCEPTIONS.STATUS.in(DSL.inline("OPEN"), DSL.inline("INVESTIGATING")));
	}

}
