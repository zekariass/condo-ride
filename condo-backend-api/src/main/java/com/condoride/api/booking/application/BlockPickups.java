package com.condoride.api.booking.application;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import com.condoride.api.admin.application.Rule;
import com.condoride.api.admin.application.Rule.Field;
import com.condoride.api.admin.application.Rule.Unit;
import com.condoride.api.admin.application.Rules;
import com.condoride.api.admin.application.Rules.Values;
import com.condoride.api.booking.application.BookingCommands.BlockPickup;
import com.condoride.api.booking.application.DriverRunViews.BlockPickupTerms;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides.Ride;

import org.springframework.stereotype.Service;

/**
 * Pickup from the passenger's block instead of the stop (technical design §8.7). The driver offers it per ride. It is
 * only for booking ahead: a ride on its way collects at its stops.
 */
@Service
public class BlockPickups {

	static final String RULE = "block_pickup";

	private static final int SANTIM = 100;

	private final Rules rules;

	private final PlaceCatalog places;

	private final BookingStore bookings;

	BlockPickups(Rules rules, PlaceCatalog places, BookingStore bookings) {
		this.rules = rules;
		this.places = places;
		this.bookings = bookings;
	}

	/** At least one birr, because the amount on a quote says that the passenger is collected at the block. */
	static Rule rule() {
		return new Rule(RULE, 1,
				List.of(Field.onOff("allowed", true), new Field("surchargeBirr", Unit.BIRR, 10, 1, 100),
						new Field("maxDistanceMetres", Unit.METRES, 500, 100, 1000),
						new Field("maxPerRide", Unit.PICKUPS, 2, 1, 4),
						new Field("detourMinutes", Unit.MINUTES, 4, 1, 15)));
	}

	/** What a passenger can be offered on this ride now, or {@code null}. */
	public Terms offered(Ride ride) {
		if (!ride.blockPickupEnabled() || !RideStatus.NOT_STARTED.contains(ride.status())) {
			return null;
		}
		Terms terms = terms();
		return terms.allowed() && bookings.blockPickups(ride.id()) < terms.maxPerRide() ? terms : null;
	}

	/** What a driver can offer on a new ride. */
	public BlockPickupTerms forDrivers() {
		Terms terms = terms();
		return new BlockPickupTerms(terms.allowed(), terms.surcharge(), terms.maxDistanceMetres(),
				(int) terms.detour().toMinutes(), terms.maxPerRide());
	}

	/**
	 * Refuses a block that is too far away, and one more than the driver collects. With the ride locked the answer holds
	 * until the booking commits.
	 */
	Terms require(Ride ride, UUID stopPlaceId, BlockPickup block) {
		Terms terms = offered(ride);
		if (terms == null) {
			throw new ApiException(ErrorCode.BLOCK_PICKUP_NOT_AVAILABLE);
		}
		if (!places.within(block.location(), terms.maxDistanceMetres()).containsKey(stopPlaceId)) {
			throw new ApiException(ErrorCode.BLOCK_PICKUP_NOT_AVAILABLE, "problem.booking.blockTooFar",
					terms.maxDistanceMetres());
		}
		return terms;
	}

	private Terms terms() {
		Values now = rules.current(RULE);
		return new Terms(now.on("allowed"), Money.etb((long) now.get("surchargeBirr") * SANTIM),
				now.get("maxDistanceMetres"), now.get("maxPerRide"), Duration.ofMinutes(now.get("detourMinutes")));
	}

	/**
	 * @param surcharge once per booking, on top of the fare
	 * @param maxDistanceMetres from the stop, as the crow flies
	 * @param detour the driver is at the block this long before the stop
	 */
	public record Terms(boolean allowed, Money surcharge, int maxDistanceMetres, int maxPerRide, Duration detour) {
	}

}
