package com.condoride.api.reward.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.fleet.application.VehicleService;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.Amount;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.reward.application.RewardTypes.Audience;
import com.condoride.api.reward.application.RewardTypes.AwardStatus;
import com.condoride.api.reward.application.RewardTypes.Metric;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.application.RewardTypes.ProgrammeStatus;
import com.condoride.api.reward.application.RewardViews.Award;
import com.condoride.api.reward.application.RewardViews.DriverRewards;
import com.condoride.api.reward.application.RewardViews.FreeJourneys;
import com.condoride.api.reward.application.RewardViews.Goal;
import com.condoride.api.reward.application.RewardViews.RewardOffer;
import com.condoride.api.reward.application.Terms.CompletedRun;
import com.condoride.api.reward.infrastructure.DriverRewardStore;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import com.condoride.api.settlement.application.CommissionWaivers;
import com.condoride.jooq.reward.tables.records.CommissionWaiversRecord;
import com.condoride.jooq.reward.tables.records.DriverAwardsRecord;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;
import com.condoride.jooq.reward.tables.records.ProgressRecord;
import com.condoride.jooq.reward.tables.records.QualifyingRidesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What drivers earn with their rides (product requirements §18): money on their earnings balance, or journeys without
 * commission. Whoever gives something has locked the programme; whoever changes an award locks it before its programme.
 */
@Service
public class DriverAwards implements CommissionWaivers {

	private static final int LATEST = 20;

	private final DriverRewardStore rewards;

	private final ProgrammeStore programmes;

	private final RewardBudget budget;

	private final ProgrammeRoutes routes;

	private final VehicleService vehicles;

	private final Ledger ledger;

	private final Notifier notifier;

	private final Clock clock;

	DriverAwards(DriverRewardStore rewards, ProgrammeStore programmes, RewardBudget budget, ProgrammeRoutes routes,
			VehicleService vehicles, Ledger ledger, Notifier notifier, Clock clock) {
		this.rewards = rewards;
		this.programmes = programmes;
		this.budget = budget;
		this.routes = routes;
		this.vehicles = vehicles;
		this.ledger = ledger;
		this.notifier = notifier;
		this.clock = clock;
	}

	// ------------------------------------------------------------------------------------------------ earning

	/**
	 * Counts a ride once in every programme it belongs to; of those that do not go together with others, only in the
	 * one that was started first.
	 *
	 * @param locked programmes of any kind
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	void count(CompletedRun ride, List<ProgrammesRecord> locked) {
		boolean alone = false;
		List<ProgrammesRecord> fitting = locked.stream()
			.filter(programme -> Terms.kind(programme).audience() == Audience.DRIVERS)
			.filter(programme -> Terms.covers(programme, ride) && ride.riders() >= programme.getMinRiders()
					&& value(programme, ride) > 0)
			.sorted(Comparator.comparing(ProgrammesRecord::getActivatedAt).thenComparing(ProgrammesRecord::getId))
			.toList();
		for (ProgrammesRecord programme : fitting) {
			if (!programme.getStackable()) {
				if (alone) {
					continue;
				}
				alone = true;
			}
			count(ride, programme);
		}
	}

	private void count(CompletedRun ride, ProgrammesRecord programme) {
		Instant now = now();
		String period = Periods.key(Terms.period(programme), ride.day());
		int value = value(programme, ride);
		boolean isNew = rewards.insert(new QualifyingRidesRecord().setProgrammeId(programme.getId())
			.setRideId(ride.rideId())
			.setDriverId(ride.driverId())
			.setPeriodKey(period)
			.setValue(value)
			.setCountedAt(now));
		if (!isNew) {
			return;
		}
		ProgressRecord progress = rewards.add(programme.getId(), ride.driverId(), period, value, programme.getThreshold(),
				now);
		if (progress.getReachedAt() != null && progress.getAwardedAt() == null) {
			give(programme, progress, now);
		}
	}

	private static int value(ProgrammesRecord programme, CompletedRun ride) {
		return switch (Metric.valueOf(programme.getMetric())) {
			case COMPLETED_RIDES -> 1;
			case ON_TIME_RIDES -> ride.onTime() ? 1 : 0;
			case OCCUPIED_SEATS -> ride.riders();
		};
	}

	/** Those who reached the goal while the budget was used up, until it is used up again. */
	@Transactional(propagation = Propagation.MANDATORY)
	void settleWaiting(ProgrammesRecord locked) {
		Instant now = now();
		for (ProgressRecord progress : rewards.waiting(locked.getId())) {
			if (!give(locked, progress, now)) {
				return;
			}
		}
	}

	private boolean give(ProgrammesRecord programme, ProgressRecord progress, Instant now) {
		if (!budget.spend(programme, Terms.dearest(programme))) {
			return false;
		}
		boolean cash = Terms.kind(programme) == ProgrammeKind.CASH_REWARD;
		UUID driverId = progress.getDriverId();
		DriverAwardsRecord award = new DriverAwardsRecord().setId(Ids.newId())
			.setProgrammeId(programme.getId())
			.setDriverId(driverId)
			.setPeriodKey(progress.getPeriodKey())
			.setRewardType(programme.getKind())
			.setStatus((cash ? AwardStatus.PAID : AwardStatus.ACTIVE).name())
			.setIssuedAt(now);
		if (cash) {
			Money amount = Money.etb(programme.getAmountMinor());
			award.setAmountMinor(amount.amountMinor())
				.setJournalId(ledger.post(new Journal("CASH_REWARD",
						"CASH_REWARD:%s:%s:%s".formatted(programme.getId(), driverId, progress.getPeriodKey()),
						new Ref("REWARD", award.getId()), null, now, Actor.SYSTEM, null,
						new Lines(driverId).debit(LedgerAccount.DRIVER_INCENTIVE_EXPENSE, amount)
							.credit(LedgerAccount.DRIVER_EARNINGS_PAYABLE, amount)
							.list())));
		}
		else {
			award.setJourneysGranted(programme.getFreeJourneys())
				.setJourneysLeft(programme.getFreeJourneys())
				.setMaxWaiverMinor(programme.getMaxAmountMinor())
				.setExpiresAt(Terms.expiry(programme, now));
		}
		rewards.insert(award);
		rewards.awarded(progress, now);
		tell(programme, award);
		return true;
	}

	private void tell(ProgrammesRecord programme, DriverAwardsRecord award) {
		Map<String, Param> params = new HashMap<>();
		params.put("name", new Name(programme.getNameEn(), programme.getNameAm()));
		if (award.getAmountMinor() != null) {
			params.put("amount", new Amount(Money.etb(award.getAmountMinor())));
		}
		else {
			params.put("count", new Count(award.getJourneysGranted()));
			params.put("amount", new Amount(Money.etb(award.getMaxWaiverMinor())));
		}
		notifier.send(new Notice(award.getAmountMinor() != null ? NoticeType.REWARD_MONEY : NoticeType.REWARD_FREE_JOURNEYS,
				award.getDriverId(), params, new Target(TargetKind.DRIVER_REWARDS, award.getDriverId(), Map.of()),
				"REWARD:" + award.getId(), null, null));
	}

	// ------------------------------------------------------------------------------------------------ using

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Money waive(UUID driverId, UUID rideId, Money commission, Instant completedAt) {
		Optional<DriverAwardsRecord> free = rewards.lockFree(driverId, completedAt);
		if (free.isEmpty()) {
			return Money.etb(0);
		}
		DriverAwardsRecord award = free.get();
		Instant now = now();
		// Money#minus refuses anything but ETB.
		long waived = Math.min(commission.amountMinor(), award.getMaxWaiverMinor());
		rewards.insert(new CommissionWaiversRecord().setRideId(rideId)
			.setAwardId(award.getId())
			.setWaivedMinor(waived)
			.setAppliedAt(now));
		int left = award.getJourneysLeft() - 1;
		award.setJourneysLeft(left);
		if (left == 0) {
			award.setStatus(AwardStatus.USED.name()).setClosedAt(now);
		}
		rewards.update(award);
		programmes.release(award.getProgrammeId(), award.getMaxWaiverMinor() - waived);
		return Money.etb(waived);
	}

	/** Free journeys that nobody used in time. */
	@Transactional
	public void expire(UUID awardId) {
		DriverAwardsRecord award = rewards.lock(awardId).orElseThrow();
		if (AwardStatus.ACTIVE.name().equals(award.getStatus()) && !award.getExpiresAt().isAfter(clock.instant())) {
			close(award, AwardStatus.EXPIRED);
		}
	}

	/** Money only as long as the driver has it; free journeys that were used stay used. */
	@Transactional(propagation = Propagation.MANDATORY)
	void takeBack(DriverAwardsRecord award, UUID approvedBy, UUID approvalId) {
		requireOpen(award);
		if (award.getAmountMinor() != null) {
			Money amount = Money.etb(award.getAmountMinor());
			UUID driverId = award.getDriverId();
			if (amount.isGreaterThan(ledger.balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE, driverId))) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.alreadyUsed");
			}
			ledger.post(new Journal("CASH_REWARD_REVERSAL", "CASH_REWARD_REVERSAL:" + award.getId(),
					new Ref("REWARD", award.getId()), award.getJournalId(), now(), Actor.staff(approvedBy), approvalId,
					new Lines(driverId).debit(LedgerAccount.DRIVER_EARNINGS_PAYABLE, amount)
						.credit(LedgerAccount.DRIVER_INCENTIVE_EXPENSE, amount)
						.list()));
			programmes.release(award.getProgrammeId(), award.getAmountMinor());
			rewards.update(award.setStatus(AwardStatus.TAKEN_BACK.name()).setClosedAt(now()));
		}
		else {
			close(award, AwardStatus.TAKEN_BACK);
		}
	}

	static void requireOpen(DriverAwardsRecord award) {
		if (!AwardStatus.PAID.name().equals(award.getStatus()) && !AwardStatus.ACTIVE.name().equals(award.getStatus())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.closed");
		}
	}

	private void close(DriverAwardsRecord award, AwardStatus status) {
		rewards.update(award.setStatus(status.name()).setClosedAt(now()));
		programmes.release(award.getProgrammeId(), award.getMaxWaiverMinor() * award.getJourneysLeft());
	}

	// ------------------------------------------------------------------------------------------------ reading

	/** Programmes for other vehicles than the driver's are left out. */
	@Transactional(readOnly = true)
	public DriverRewards rewards(UUID driverId) {
		LocalDate today = LocalDate.ofInstant(clock.instant(), TimeConfig.ADDIS_ABABA);
		List<ProgrammesRecord> running = programmes.running(Audience.DRIVERS.kinds(), today);
		List<ProgressRecord> progress = rewards.progress(driverId, Periods.keys(today));
		List<DriverAwardsRecord> free = rewards.free(driverId, clock.instant());
		List<DriverAwardsRecord> latest = rewards.ofDriver(driverId, LATEST);
		Map<UUID, ProgrammesRecord> known = programmes.findAll(Stream
			.of(running.stream().map(ProgrammesRecord::getId), progress.stream().map(ProgressRecord::getProgrammeId),
					free.stream().map(DriverAwardsRecord::getProgrammeId),
					latest.stream().map(DriverAwardsRecord::getProgrammeId))
			.flatMap(ids -> ids)
			.collect(Collectors.toSet()));
		Set<String> categories = vehicles.ofDriver(driverId)
			.stream()
			.filter(vehicle -> vehicle.status() == Vehicles.Status.APPROVED)
			.map(VehicleView::categoryCode)
			.collect(Collectors.toSet());
		return new DriverRewards(free.stream().map(award -> free(award, known.get(award.getProgrammeId()))).toList(),
				goals(running, progress, known, categories, today),
				latest.stream().map(award -> view(award, known.get(award.getProgrammeId()))).toList());
	}

	private List<Goal> goals(List<ProgrammesRecord> running, List<ProgressRecord> progress,
			Map<UUID, ProgrammesRecord> known, Set<String> categories, LocalDate today) {
		Map<UUID, List<RewardViews.RouteRef>> routesOf = routes.of(known.values());
		List<Goal> goals = new ArrayList<>();
		// First what waits: reached, perhaps in a period that is over or a programme that is paused.
		for (ProgressRecord row : progress) {
			if (row.getReachedAt() != null && row.getAwardedAt() == null) {
				ProgrammesRecord programme = known.get(row.getProgrammeId());
				if (!Terms.is(programme, ProgrammeStatus.ENDED)) {
					goals.add(goal(programme, row, true, today, routesOf));
				}
			}
		}
		for (ProgrammesRecord programme : running) {
			String key = Periods.key(Terms.period(programme), today);
			ProgressRecord current = progress.stream()
				.filter(row -> row.getProgrammeId().equals(programme.getId()) && row.getPeriodKey().equals(key))
				.findFirst()
				.orElse(null);
			boolean waiting = current != null && current.getReachedAt() != null && current.getAwardedAt() == null;
			boolean mine = programme.getVehicleCategories().length == 0
					|| Stream.of(programme.getVehicleCategories()).anyMatch(categories::contains);
			if (!waiting && (mine || current != null)) {
				goals.add(goal(programme, current, false, today, routesOf));
			}
		}
		return goals;
	}

	private static Goal goal(ProgrammesRecord programme, ProgressRecord progress, boolean waiting, LocalDate today,
			Map<UUID, List<RewardViews.RouteRef>> routesOf) {
		boolean cash = programme.getAmountMinor() != null;
		return new Goal(programme.getId(), programme.getNameEn(), programme.getNameAm(),
				Metric.valueOf(programme.getMetric()), programme.getThreshold(), progress == null ? 0 : progress.getValue(),
				Terms.period(programme), Periods.lastDay(Terms.period(programme), today, programme.getEndsOn()),
				progress != null && progress.getReachedAt() != null, waiting, programme.getMinRiders(),
				programme.getPeakOnly(), routesOf.get(programme.getId()), List.of(programme.getVehicleCategories()),
				new RewardOffer(cash ? Money.etb(programme.getAmountMinor()) : null, programme.getFreeJourneys(),
						cash ? null : Money.etb(programme.getMaxAmountMinor()), programme.getValidDays()));
	}

	private static FreeJourneys free(DriverAwardsRecord award, ProgrammesRecord programme) {
		return new FreeJourneys(award.getId(), programme.getNameEn(), programme.getNameAm(), award.getJourneysLeft(),
				award.getJourneysGranted(), Money.etb(award.getMaxWaiverMinor()), award.getExpiresAt());
	}

	private static Award view(DriverAwardsRecord award, ProgrammesRecord programme) {
		return new Award(award.getId(), programme.getNameEn(), programme.getNameAm(),
				award.getAmountMinor() == null ? null : Money.etb(award.getAmountMinor()), award.getJourneysGranted(),
				AwardStatus.valueOf(award.getStatus()), award.getIssuedAt());
	}

	/** In the microseconds that PostgreSQL stores. */
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
