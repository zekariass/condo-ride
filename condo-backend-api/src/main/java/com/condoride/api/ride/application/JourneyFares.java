package com.condoride.api.ride.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.RouteCatalog.Stop;
import com.condoride.api.platform.money.Money;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.pricing.application.Fares.Section;
import com.condoride.api.ride.application.JourneyPlan.Location;
import com.condoride.api.ride.application.RideViews.FullOccupancy;
import com.condoride.api.ride.application.RideViews.SectionFare;

import org.springframework.stereotype.Component;

/** Platform fares of a planned journey. Fails when any bookable section, or the whole route, has no fare. */
@Component
class JourneyFares {

	private final Fares fares;

	JourneyFares(Fares fares) {
		this.fares = fares;
	}

	Fare of(JourneyPlan plan) {
		Price full = fares.price(section(plan, plan.route().stops().getFirst(), plan.route().stops().getLast()),
				plan.seats());
		List<Section> sections = new ArrayList<>();
		for (Location from : plan.locations()) {
			for (Location to : plan.locations()) {
				if (from.pickup() && to.dropoff() && from.stop().seq() < to.stop().seq()) {
					sections.add(section(plan, from.stop(), to.stop()));
				}
			}
		}
		List<Price> prices = fares.priceAll(sections, 1);
		List<SectionFare> sectionFares = new ArrayList<>();
		for (int i = 0; i < sections.size(); i++) {
			sectionFares.add(new SectionFare(sections.get(i).fromPlaceId(), sections.get(i).toPlaceId(),
					prices.get(i).farePerSeat()));
		}
		return new Fare(full.farePerSeat(), full.fareTableId(), List.copyOf(sectionFares),
				new FullOccupancy(full.total(), full.commission(), full.total().minus(full.commission())));
	}

	private static Section section(JourneyPlan plan, Stop from, Stop to) {
		var route = plan.route().route();
		return new Section(route.id(), route.directionType(), route.originCommunityId(), plan.vehicle().categoryCode(),
				from.placeId(), to.placeId(), to.offsetM() - from.offsetM(), to.typicalOffsetS() - from.typicalOffsetS(),
				plan.timeAt(from));
	}

	/** @param fareTableId {@code null} when the distance rule priced the full route */
	record Fare(Money perSeatFullRoute, UUID fareTableId, List<SectionFare> sections, FullOccupancy fullOccupancy) {
	}

}
