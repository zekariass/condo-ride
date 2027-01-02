package com.condoride.api.payment.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.payment.application.Refunds.Refund;
import com.condoride.api.platform.money.Money;
import com.condoride.jooq.payment.tables.records.PaymentIntentsRecord;
import com.condoride.jooq.payment.tables.records.ProviderEventsRecord;
import com.condoride.jooq.payment.tables.records.ReconciliationExceptionsRecord;
import com.condoride.jooq.payment.tables.records.RefundsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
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

	public int countWaitingRefunds() {
		return db.fetchCount(REFUNDS, REFUNDS.STATUS.eq(DSL.inline("MANUAL_PENDING")));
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
