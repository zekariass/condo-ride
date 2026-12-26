package com.condoride.api.reward.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.application.RewardTypes.ProgrammeStatus;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Record2;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.reward.Tables.CREDITS;
import static com.condoride.jooq.reward.Tables.DRIVER_AWARDS;
import static com.condoride.jooq.reward.Tables.PROGRAMMES;
import static com.condoride.jooq.reward.Tables.PROGRESS;
import static com.condoride.jooq.reward.Tables.REFERRALS;

/** Programmes with their budgets. */
@Repository
public class ProgrammeStore {

	private static final Condition ACTIVE = PROGRAMMES.STATUS.eq(DSL.inline(ProgrammeStatus.ACTIVE.name()));

	private final DSLContext db;

	ProgrammeStore(DSLContext db) {
		this.db = db;
	}

	public void insert(ProgrammesRecord programme) {
		db.insertInto(PROGRAMMES).set(programme).execute();
	}

	/** Everything but what is used of the budget, with a new version. The caller holds the row's lock. */
	public void update(ProgrammesRecord programme) {
		programme.setVersion(programme.getVersion() + 1);
		ProgrammesRecord values = programme.copy();
		values.setId(programme.getId());
		values.touched(PROGRAMMES.BUDGET_USED_MINOR, false);
		db.update(PROGRAMMES).set(values).where(PROGRAMMES.ID.eq(programme.getId())).execute();
	}

	public Optional<ProgrammesRecord> find(UUID id) {
		return db.selectFrom(PROGRAMMES).where(PROGRAMMES.ID.eq(id)).fetchOptional();
	}

	public Map<UUID, ProgrammesRecord> findAll(Collection<UUID> ids) {
		return db.selectFrom(PROGRAMMES).where(PROGRAMMES.ID.in(ids)).fetchMap(PROGRAMMES.ID);
	}

	public Optional<ProgrammesRecord> lock(UUID id) {
		return db.selectFrom(PROGRAMMES).where(PROGRAMMES.ID.eq(id)).forUpdate().fetchOptional();
	}

	/** Newest first. */
	public List<ProgrammesRecord> list(Collection<ProgrammeKind> kinds) {
		return db.selectFrom(PROGRAMMES)
			.where(PROGRAMMES.KIND.in(names(kinds)))
			.orderBy(PROGRAMMES.CREATED_AT.desc(), PROGRAMMES.ID.desc())
			.fetch();
	}

	/** Active and begun, the one that was started first before the others. */
	public List<ProgrammesRecord> running(Collection<ProgrammeKind> kinds, LocalDate today) {
		return db.selectFrom(PROGRAMMES)
			.where(ACTIVE)
			.and(PROGRAMMES.KIND.in(names(kinds)))
			.and(on(today))
			.orderBy(PROGRAMMES.ACTIVATED_AT, PROGRAMMES.ID)
			.fetch();
	}

	/**
	 * Those a completed ride can count for, locked in the order of their ids: every transaction that gives rewards
	 * begins like this, so that they wait for each other instead of deadlocking.
	 *
	 * @param passengers those of the ride: their invitations are honoured when the programme has ended, too
	 */
	public List<ProgrammesRecord> lockRunning(Collection<UUID> passengers) {
		return db.selectFrom(PROGRAMMES)
			.where(ACTIVE.or(PROGRAMMES.STATUS.eq(ProgrammeStatus.ENDED.name())
				.and(PROGRAMMES.ID.in(DSL.select(REFERRALS.PROGRAMME_ID)
					.from(REFERRALS)
					.where(REFERRALS.FRIEND_ID.in(passengers))
					.and(REFERRALS.STATUS.eq("PENDING"))))))
			.orderBy(PROGRAMMES.ID)
			.forUpdate()
			.fetch();
	}

	/**
	 * Takes this from the budget.
	 *
	 * @return {@code false}, with nothing changed, when that much is not left or nothing is given any more
	 */
	public boolean spend(UUID id, long amount) {
		return db.update(PROGRAMMES)
			.set(PROGRAMMES.BUDGET_USED_MINOR, PROGRAMMES.BUDGET_USED_MINOR.plus(amount))
			.where(PROGRAMMES.ID.eq(id))
			.and(PROGRAMMES.STATUS.in(ProgrammeStatus.ACTIVE.name(), ProgrammeStatus.ENDED.name()))
			.and(PROGRAMMES.BUDGET_USED_MINOR.plus(amount).le(PROGRAMMES.BUDGET_MINOR))
			.execute() == 1;
	}

	/** Gives back what was set aside and is not needed, or was taken back. */
	public void release(UUID id, long amount) {
		if (amount > 0) {
			db.update(PROGRAMMES)
				.set(PROGRAMMES.BUDGET_USED_MINOR, PROGRAMMES.BUDGET_USED_MINOR.minus(amount))
				.where(PROGRAMMES.ID.eq(id))
				.execute();
		}
	}

	/** @return {@code false} when it was not active */
	public boolean pauseOutOfBudget(UUID id) {
		return db.update(PROGRAMMES)
			.set(PROGRAMMES.STATUS, ProgrammeStatus.PAUSED.name())
			.set(PROGRAMMES.OUT_OF_BUDGET, true)
			.set(PROGRAMMES.VERSION, PROGRAMMES.VERSION.plus(1))
			.where(PROGRAMMES.ID.eq(id))
			.and(ACTIVE)
			.execute() == 1;
	}

	/** Started ones whose last day was before this one. */
	public List<UUID> over(LocalDate day) {
		return db.select(PROGRAMMES.ID)
			.from(PROGRAMMES)
			.where(PROGRAMMES.STATUS.in(ProgrammeStatus.ACTIVE.name(), ProgrammeStatus.PAUSED.name()))
			.and(PROGRAMMES.ENDS_ON.lt(day))
			.orderBy(PROGRAMMES.ID)
			.fetch(PROGRAMMES.ID);
	}

	/**
	 * By programme id: drivers who have begun and not reached the goal in the current period, or friends who have not
	 * ridden often enough yet.
	 */
	public Map<UUID, Integer> onTheWay(Collection<UUID> ids, Collection<String> currentPeriods) {
		return db.select(PROGRESS.PROGRAMME_ID, DSL.count())
			.from(PROGRESS)
			.where(PROGRESS.PROGRAMME_ID.in(ids))
			.and(PROGRESS.PERIOD_KEY.in(currentPeriods))
			.and(PROGRESS.REACHED_AT.isNull())
			.groupBy(PROGRESS.PROGRAMME_ID)
			.unionAll(DSL.select(REFERRALS.PROGRAMME_ID, DSL.count())
				.from(REFERRALS)
				.where(REFERRALS.PROGRAMME_ID.in(ids))
				.and(REFERRALS.STATUS.eq("PENDING"))
				.groupBy(REFERRALS.PROGRAMME_ID))
			.fetchMap(Record2::value1, Record2::value2);
	}

	/** By programme id: how many different people have received something and kept it. */
	public Map<UUID, Integer> rewarded(Collection<UUID> ids) {
		return db.select(DRIVER_AWARDS.PROGRAMME_ID, DSL.countDistinct(DRIVER_AWARDS.DRIVER_ID))
			.from(DRIVER_AWARDS)
			.where(DRIVER_AWARDS.PROGRAMME_ID.in(ids))
			.and(DRIVER_AWARDS.STATUS.ne("TAKEN_BACK"))
			.groupBy(DRIVER_AWARDS.PROGRAMME_ID)
			.unionAll(DSL.select(CREDITS.PROGRAMME_ID, DSL.countDistinct(CREDITS.USER_ID))
				.from(CREDITS)
				.where(CREDITS.PROGRAMME_ID.in(ids))
				.and(CREDITS.STATUS.ne("TAKEN_BACK"))
				.groupBy(CREDITS.PROGRAMME_ID))
			.fetchMap(Record2::value1, Record2::value2);
	}

	private static Condition on(LocalDate day) {
		return PROGRAMMES.STARTS_ON.le(day).and(PROGRAMMES.ENDS_ON.isNull().or(PROGRAMMES.ENDS_ON.ge(day)));
	}

	private static List<String> names(Collection<ProgrammeKind> kinds) {
		return kinds.stream().map(Enum::name).toList();
	}

	/** Of a list that continues: newest first. */
	public record Position(Instant at, UUID id) {
	}

}
