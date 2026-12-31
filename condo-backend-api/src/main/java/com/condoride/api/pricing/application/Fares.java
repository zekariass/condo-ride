package com.condoride.api.pricing.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.platform.money.Money;

/**
 * Platform fares for other modules (technical design §12). Pricing knows nothing about rides or bookings: callers pass
 * the section they want priced. Fares come only from platform rules; there is no driver adjustment (D-34).
 */
public interface Fares {

	/**
	 * Prices one section now, without storing anything. {@code FARE_NOT_AVAILABLE} when neither a fare table entry nor
	 * a distance rule, or no commission rule, is in effect at {@link Section#pickupAt()}.
	 */
	Price price(Section section, int seats);

	/** {@link #price} for several sections of one route, category and time, reading the rules once. Same order. */
	List<Price> priceAll(List<Section> sections, int seats);

	/**
	 * {@link #priceAll} for sections of any routes, categories and times, still reading the rules once. A section
	 * without a fare gives an empty result instead of failing the others. Same order.
	 */
	List<Optional<Price>> priceAvailable(List<Section> sections, int seats);

	/** Prices and stores a quote for a passenger; it expires after {@code pricing.quote-ttl} (10 minutes). */
	default Quote quote(UUID passengerId, UUID rideId, Section section, int seats) {
		return quote(passengerId, rideId, section, seats, Money.etb(0));
	}

	/** @param pickupSurcharge for the whole booking, on top of the fare; no commission is taken from it */
	Quote quote(UUID passengerId, UUID rideId, Section section, int seats, Money pickupSurcharge);

	/** Also returns expired quotes: the caller compares {@link Quote#expiresAt()}. */
	Optional<Quote> findQuote(UUID quoteId);

	/**
	 * @param directionType OUTBOUND, RETURN or OTHER
	 * @param distanceM along the route between the two locations
	 * @param pickupAt planned pickup; decides which rule versions and time bands apply
	 */
	record Section(UUID routeId, String directionType, UUID originCommunityId, String vehicleCategoryCode,
			UUID fromPlaceId, UUID toPlaceId, int distanceM, int durationS, Instant pickupAt) {
	}

	/**
	 * @param total the driver's fare for all seats and the commission base
	 * @param payable what the passenger pays: total − platform discount + tax + pickup surcharge
	 * @param pickupSurcharge once per booking, for a pickup from the block; not a part of the fare
	 * @param fareTableId the table used, or {@code null} when the distance rule priced it
	 * @param lines the visible breakdown per seat, adding up to {@code farePerSeat}
	 */
	record Price(Money farePerSeat, Money total, Money platformDiscount, Money tax, Money pickupSurcharge, Money payable,
			Money commission, int commissionRateBps, UUID commissionRuleId, UUID fareTableId, List<Line> lines) {

		Price withPickupSurcharge(Money surcharge) {
			return new Price(farePerSeat, total, platformDiscount, tax, surcharge,
					payable.minus(pickupSurcharge).plus(surcharge), commission, commissionRateBps, commissionRuleId, fareTableId,
					lines);
		}

	}

	/** @param code FIXED_FARE, BASE, DISTANCE, TIME, MINIMUM_FARE, MAXIMUM_FARE, DIRECTIONAL or ROUNDING */
	record Line(String code, Money amount) {
	}

	record Quote(UUID id, UUID passengerId, UUID rideId, Section section, int seats, Price price, Instant expiresAt) {
	}

}
