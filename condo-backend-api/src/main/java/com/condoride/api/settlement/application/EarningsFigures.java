package com.condoride.api.settlement.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.settlement.infrastructure.EarningsStore;

import org.springframework.stereotype.Service;

/** What drivers earned with completed trips, as settled: for reports and for the revenue office. */
@Service
public class EarningsFigures {

	private final EarningsStore earnings;

	EarningsFigures(EarningsStore earnings) {
		this.earnings = earnings;
	}

	/** By trip; those that are not settled are left out. */
	public Map<UUID, Earned> of(Collection<UUID> rideIds) {
		return rideIds.isEmpty() ? Map.of() : earnings.ofRides(rideIds);
	}

	/** Every driver with a trip completed in the time. */
	public List<DriverTotal> byDriver(Instant from, Instant until) {
		return earnings.byDriver(from, until);
	}

	/**
	 * In santim.
	 *
	 * @param cashFaresMinor only cash that was handed over
	 * @param pickupSurchargesMinor for pickups from a block, without commission
	 * @param commissionMinor what is left of it after free journeys and commission that was taken back
	 */
	public record Earned(long cashFaresMinor, long digitalFaresMinor, long pickupSurchargesMinor,
			long commissionMinor) {

		public long netMinor() {
			return cashFaresMinor + digitalFaresMinor + pickupSurchargesMinor - commissionMinor;
		}

	}

	public record DriverTotal(UUID driverId, int trips, int passengers, Earned earned) {
	}

}
