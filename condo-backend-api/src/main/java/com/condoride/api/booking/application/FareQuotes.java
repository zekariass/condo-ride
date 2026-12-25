package com.condoride.api.booking.application;

import java.time.Clock;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.Bookability.Trip;
import com.condoride.api.booking.application.BookingCommands.NewQuote;
import com.condoride.api.booking.application.BookingViews.FareQuote;
import com.condoride.api.booking.application.BookingViews.FareQuoteLine;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.pricing.application.Fares.Quote;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;

import org.springframework.stereotype.Service;

/** Binding prices for a section the passenger could book at this moment (API specification §2.4). */
@Service
public class FareQuotes {

	private final Rides rides;

	private final RideRuns runs;

	private final Bookability bookability;

	private final CashEligibility cash;

	private final Fares fares;

	private final RateLimiter rateLimiter;

	private final BookingProperties properties;

	private final Clock clock;

	FareQuotes(Rides rides, RideRuns runs, Bookability bookability, CashEligibility cash, Fares fares,
			RateLimiter rateLimiter, BookingProperties properties, Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.bookability = bookability;
		this.cash = cash;
		this.fares = fares;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.clock = clock;
	}

	/** Reserves nothing: the booking checks everything again. */
	public FareQuote quote(UUID passengerId, NewQuote request) {
		// Here and not on bookings: a 429 stored under an idempotency key would be replayed for a day.
		rateLimiter.hit("booking:quote:" + passengerId, properties.quotesPerPassenger());
		Ride ride = rides.find(request.rideId())
			.filter(found -> found.status() != RideStatus.DRAFT)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		Progress progress = runs.progress(Set.of(ride.id())).get(ride.id());
		bookability.requireNoOtherBooking(ride, passengerId);
		Trip trip = bookability.check(ride, passengerId, request.pickupPlaceId(), request.dropoffPlaceId(), progress,
				clock.instant());
		bookability.requireFreeTime(trip, passengerId);
		bookability.requireSeats(trip, request.seats());
		if (!ride.digitalAllowed() && !cash.restricted(Set.of(ride.driverId())).isEmpty()) {
			throw new ApiException(ErrorCode.CASH_NOT_AVAILABLE);
		}
		Quote quote = fares.quote(passengerId, ride.id(), trip.section(), request.seats());
		Price price = quote.price();
		return new FareQuote(quote.id(), quote.expiresAt(), price.farePerSeat(),
				price.lines().stream().map(line -> new FareQuoteLine(line.code(), line.amount())).toList(),
				price.total(), price.platformDiscount(), price.tax(), price.payable());
	}

}
