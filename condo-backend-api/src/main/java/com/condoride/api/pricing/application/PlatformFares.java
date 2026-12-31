package com.condoride.api.pricing.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.pricing.application.PriceRules.Priced;
import com.condoride.api.pricing.application.PriceRules.RuleRefs;
import com.condoride.api.pricing.application.PriceRules.RuleSet;
import com.condoride.api.pricing.domain.DirectionalRule.Trip;
import com.condoride.api.pricing.infrastructure.QuoteStore;
import com.condoride.jooq.pricing.tables.records.FareQuotesRecord;
import org.jooq.JSONB;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PlatformFares implements Fares {

	private final PriceRules rules;

	private final QuoteStore quotes;

	private final RuleWorkflow workflow;

	private final PricingProperties properties;

	private final JsonMapper json;

	PlatformFares(PriceRules rules, QuoteStore quotes, RuleWorkflow workflow, PricingProperties properties,
			JsonMapper json) {
		this.rules = rules;
		this.quotes = quotes;
		this.workflow = workflow;
		this.properties = properties;
		this.json = json;
	}

	@Override
	public Price price(Section section, int seats) {
		return priceAll(List.of(section), seats).getFirst();
	}

	@Override
	public List<Price> priceAll(List<Section> sections, int seats) {
		return priceAvailable(sections, seats).stream()
			.map(price -> price.orElseThrow(() -> new ApiException(ErrorCode.FARE_NOT_AVAILABLE)))
			.toList();
	}

	/** Each section is priced with the rules at its own pickup time, picked from one read of them all. */
	@Override
	public List<Optional<Price>> priceAvailable(List<Section> sections, int seats) {
		Map<Trip, RuleSet> known = rules.inEffect(sections.stream().map(PlatformFares::trip).toList());
		return sections.stream()
			.map(section -> known.get(trip(section)).tryPrice(section, seats).map(Priced::price))
			.toList();
	}

	@Override
	@Transactional
	public Quote quote(UUID passengerId, UUID rideId, Section requested, int seats, Money pickupSurcharge) {
		Section section = new Section(requested.routeId(), requested.directionType(), requested.originCommunityId(),
				requested.vehicleCategoryCode(), requested.fromPlaceId(), requested.toPlaceId(), requested.distanceM(),
				requested.durationS(), micros(requested.pickupAt()));
		Priced priced = rules.inEffect(trip(section)).price(section, seats);
		Price price = priced.price().withPickupSurcharge(pickupSurcharge);
		Instant now = workflow.now();
		Quote quote = new Quote(Ids.newId(), passengerId, rideId, section, seats, price,
				micros(now.plus(properties.quoteTtl())));
		quotes.insert(new FareQuotesRecord().setId(quote.id())
			.setContext("RIDE")
			.setRideId(rideId)
			.setPassengerUserId(passengerId)
			.setRouteId(section.routeId())
			.setDirectionType(section.directionType())
			.setOriginCommunityId(section.originCommunityId())
			.setVehicleCategoryCode(section.vehicleCategoryCode())
			.setFromPlaceId(section.fromPlaceId())
			.setToPlaceId(section.toPlaceId())
			.setDistanceM(section.distanceM())
			.setDurationS(section.durationS())
			.setPickupAt(section.pickupAt())
			.setSeats(Short.parseShort(Integer.toString(seats)))
			.setFarePerSeatMinor(price.farePerSeat().amountMinor())
			.setFareTotalMinor(price.total().amountMinor())
			.setPlatformDiscountMinor(price.platformDiscount().amountMinor())
			.setTaxMinor(price.tax().amountMinor())
			.setPickupSurchargeMinor(price.pickupSurcharge().amountMinor())
			.setPassengerPayableMinor(price.payable().amountMinor())
			.setCurrency(price.total().currency())
			.setLines(JSONB.valueOf(json.writeValueAsString(price.lines())))
			.setFareRuleRef(JSONB.valueOf(json.writeValueAsString(priced.rules())))
			.setCommissionRuleId(price.commissionRuleId())
			.setCommissionRateBps(price.commissionRateBps())
			.setCommissionMinor(price.commission().amountMinor())
			.setTaxRegime("NONE")
			.setExpiresAt(quote.expiresAt())
			.setCreatedAt(now));
		return quote;
	}

	/** Built from the stored amounts only; no rule is read again. */
	@Override
	public Optional<Quote> findQuote(UUID quoteId) {
		return quotes.find(quoteId).map(row -> {
			String currency = row.getCurrency();
			Price price = new Price(new Money(row.getFarePerSeatMinor(), currency),
					new Money(row.getFareTotalMinor(), currency), new Money(row.getPlatformDiscountMinor(), currency),
					new Money(row.getTaxMinor(), currency), new Money(row.getPickupSurchargeMinor(), currency),
					new Money(row.getPassengerPayableMinor(), currency),
					new Money(row.getCommissionMinor(), currency), row.getCommissionRateBps(),
					row.getCommissionRuleId(),
					json.readValue(row.getFareRuleRef().data(), RuleRefs.class).fareTableId(),
					List.of(json.readValue(row.getLines().data(), Line[].class)));
			Section section = new Section(row.getRouteId(), row.getDirectionType(), row.getOriginCommunityId(),
					row.getVehicleCategoryCode(), row.getFromPlaceId(), row.getToPlaceId(), row.getDistanceM(),
					row.getDurationS(), row.getPickupAt());
			return new Quote(row.getId(), row.getPassengerUserId(), row.getRideId(), section, row.getSeats(), price,
					row.getExpiresAt());
		});
	}

	/** Truncated like the stored periods: a nanosecond before a boundary must not round up into the next rule. */
	private static Trip trip(Section section) {
		return new Trip(section.routeId(), section.directionType(), section.originCommunityId(),
				section.vehicleCategoryCode(), micros(section.pickupAt()));
	}

	private static Instant micros(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MICROS);
	}

}
