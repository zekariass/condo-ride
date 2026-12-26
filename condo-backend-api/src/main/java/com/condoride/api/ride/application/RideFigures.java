package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.condoride.api.ride.infrastructure.RideFiguresStore;

import org.springframework.stereotype.Service;

/** What became of the trips of some days, one line for each: for reports and for the files that authorities ask for. */
@Service
public class RideFigures {

	private final RideFiguresStore store;

	RideFigures(RideFiguresStore store) {
		this.store = store;
	}

	/** Every published trip whose planned departure lies in the time, also those called off; in that order. */
	public List<Trip> departing(Instant from, Instant until) {
		return store.departing(from, until);
	}

	/** Where the vehicle was during these trips, by trip and time, as far as the trail is still kept. */
	public void trail(List<UUID> rideIds, Consumer<Position> to) {
		rideIds.forEach(ride -> store.trail(ride).forEach(to));
	}

	/**
	 * @param startedAt {@code null} until it left; {@code endedAt} until it arrived or was called off
	 * @param seatsTaken on its fullest section
	 * @param seatMetersOffered every seat over the whole route; {@code seatMetersTaken} those that were booked
	 */
	public record Trip(UUID id, UUID driverId, UUID vehicleId, String vehicleCategory, UUID routeVersionId,
			String direction, RideStatus status, Instant departureAt, Instant arrivalAt, Instant startedAt,
			Instant endedAt, int seatsOffered, int seatsTaken, long seatMetersOffered, long seatMetersTaken) {

		public boolean calledOff() {
			return status == RideStatus.CANCELLED || status == RideStatus.NOT_OPERATED;
		}

		/** Whether it left as planned; {@code null} while that is still open, and for a trip that was called off. */
		public Boolean onTime(Instant now) {
			Instant latest = departureAt.plus(Punctuality.TOLERANCE);
			if (startedAt != null) {
				return !startedAt.isAfter(latest);
			}
			return calledOff() || !now.isAfter(latest) ? null : Boolean.FALSE;
		}

	}

	/** @param speedMps and {@code accuracyM} {@code null} when the phone did not say */
	public record Position(UUID rideId, Instant at, double lat, double lng, Float speedMps, Float accuracyM) {
	}

}
