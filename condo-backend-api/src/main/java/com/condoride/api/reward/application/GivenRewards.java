package com.condoride.api.reward.application;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.driver.application.DriverDirectory;
import com.condoride.api.driver.application.DriverDirectory.DriverContact;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Contact;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.reward.application.RewardTypes.Audience;
import com.condoride.api.reward.application.RewardTypes.AwardStatus;
import com.condoride.api.reward.application.RewardTypes.CreditSource;
import com.condoride.api.reward.application.RewardViews.Given;
import com.condoride.api.reward.application.RewardViews.Summary;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.DriverRewardStore;
import com.condoride.api.reward.infrastructure.ProgrammeStore.Position;
import com.condoride.jooq.reward.tables.records.CreditsRecord;
import com.condoride.jooq.reward.tables.records.DriverAwardsRecord;

import org.springframework.stereotype.Service;

/** Who received what, and what it costs, for staff. */
@Service
public class GivenRewards {

	private final Programmes programmes;

	private final DriverRewardStore awards;

	private final CreditStore credits;

	private final DriverDirectory drivers;

	private final AccountDirectory accounts;

	private final Ledger ledger;

	private final Clock clock;

	GivenRewards(Programmes programmes, DriverRewardStore awards, CreditStore credits, DriverDirectory drivers,
			AccountDirectory accounts, Ledger ledger, Clock clock) {
		this.programmes = programmes;
		this.awards = awards;
		this.credits = credits;
		this.drivers = drivers;
		this.accounts = accounts;
		this.ledger = ledger;
		this.clock = clock;
	}

	/** Newest first. */
	public CursorPage<Given> list(UUID viewer, UUID programmeId, String cursor, Integer requestedLimit) {
		int limit = Cursors.limit(requestedLimit);
		Position after = position(cursor);
		Set<String> asked = programmes.open(viewer, programmeId)
			.stream()
			.filter(request -> RewardRequests.REVERSAL.equals(request.type()))
			.map(Approval::target)
			.map(target -> target.id())
			.collect(Collectors.toSet());
		if (Terms.kind(programmes.find(programmeId)).audience() == Audience.DRIVERS) {
			return page(awards.ofProgramme(programmeId, after, limit + 1), limit, rows -> {
				Map<UUID, DriverContact> people = drivers
					.findAll(rows.stream().map(DriverAwardsRecord::getDriverId).collect(Collectors.toSet()));
				return rows.stream().map(row -> view(row, people.get(row.getDriverId()), asked)).toList();
			});
		}
		return page(credits.ofProgramme(programmeId, after, limit + 1), limit, rows -> {
			Map<UUID, Contact> people = accounts
				.contacts(rows.stream().map(CreditsRecord::getUserId).collect(Collectors.toSet()));
			return rows.stream().map(row -> view(row, people.get(row.getUserId()), asked)).toList();
		});
	}

	private static <T> CursorPage<Given> page(List<T> rows, int limit, Function<List<T>, List<Given>> views) {
		List<Given> items = views.apply(rows.subList(0, Math.min(limit, rows.size())));
		if (rows.size() <= limit) {
			return CursorPage.last(items);
		}
		Given last = items.getLast();
		return new CursorPage<>(items, Cursors.encode(last.at().toString(), last.id().toString()));
	}

	private static Given view(DriverAwardsRecord row, DriverContact driver, Set<String> asked) {
		return new Given(row.getId(), row.getDriverId(), driver.name(), driver.phoneMasked(),
				Periods.firstDay(row.getPeriodKey()), null, money(row.getAmountMinor()), row.getJourneysGranted(),
				row.getJourneysLeft(), AwardStatus.valueOf(row.getStatus()), row.getIssuedAt(), row.getExpiresAt(),
				asked.contains(row.getId().toString()));
	}

	private static Given view(CreditsRecord row, Contact person, Set<String> asked) {
		return new Given(row.getId(), row.getUserId(), RewardedPeople.name(person), person.phoneMasked(), null,
				CreditSource.valueOf(row.getSource()), money(row.getAmountMinor()), null, null,
				AwardStatus.valueOf(row.getStatus()), row.getCreatedAt(), row.getExpiresAt(),
				asked.contains(row.getId().toString()));
	}

	/** @param month {@code 2026-12}; {@code null} for the current one */
	public Summary summary(String month) {
		YearMonth wanted = month == null ? YearMonth.now(clock.withZone(TimeConfig.ADDIS_ABABA)) : parse(month);
		Instant from = wanted.atDay(1).atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant();
		Instant to = wanted.plusMonths(1).atDay(1).atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant();
		Money waived = Money.etb(awards.waived(from, to));
		Money commission = ledger.turnover(LedgerAccount.COMMISSION_REVENUE, from, to).plus(waived);
		Money driverRewards = ledger.turnover(LedgerAccount.DRIVER_INCENTIVE_EXPENSE, from, to).plus(waived);
		Money passengerCredit = ledger.turnover(LedgerAccount.PASSENGER_PROMOTION_EXPENSE, from, to);
		return new Summary(wanted.toString(), commission, driverRewards, passengerCredit,
				commission.minus(driverRewards).minus(passengerCredit));
	}

	private static YearMonth parse(String month) {
		try {
			return YearMonth.parse(month);
		}
		catch (DateTimeException ex) {
			throw FieldErrors.of("month", "must be like 2026-12");
		}
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

	private static Money money(Long santim) {
		return santim == null ? null : Money.etb(santim);
	}

}
