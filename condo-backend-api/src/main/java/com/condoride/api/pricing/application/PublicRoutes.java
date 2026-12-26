package com.condoride.api.pricing.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import com.condoride.api.fleet.application.VehicleCategories;
import com.condoride.api.fleet.application.VehicleCategories.VehicleCategory;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.geo.application.RouteCatalog.Stop;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.pricing.application.Fares.Section;
import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.stereotype.Service;

/** What the website tells everybody: where Condo Ride goes and what a seat costs (API specification §2.7). */
@Service
public class PublicRoutes {

	private final RouteCatalog routes;

	private final VehicleCategories categories;

	private final Fares fares;

	private final RateLimiter limiter;

	private final FieldCipher cipher;

	private final PricingProperties properties;

	private final Clock clock;

	PublicRoutes(RouteCatalog routes, VehicleCategories categories, Fares fares, RateLimiter limiter,
			FieldCipher cipher, PricingProperties properties, Clock clock) {
		this.routes = routes;
		this.categories = categories;
		this.fares = fares;
		this.limiter = limiter;
		this.cipher = cipher;
		this.properties = properties;
		this.clock = clock;
	}

	/** ACTIVE routes in the order of their codes, priced with the rules in effect now. */
	public List<PublicRoute> list(String clientAddress) {
		limiter.hit("public-routes:" + cipher.keyedHash(RateLimiter.ipBucket(clientAddress), "pricing.public-routes.address"),
				properties.publicViewsPerAddress());
		List<RouteVersion> active = routes.active().stream().filter(version -> version.stops().size() > 1).toList();
		List<VehicleCategory> vehicles = categories.active();
		Instant now = clock.instant();
		List<Optional<Price>> prices = fares.priceAvailable(active.stream()
			.flatMap(version -> vehicles.stream().map(vehicle -> wholeWay(version, vehicle.code(), now)))
			.toList(), 1);
		return IntStream.range(0, active.size())
			.mapToObj(i -> view(active.get(i), prices.subList(i * vehicles.size(), (i + 1) * vehicles.size())))
			.toList();
	}

	private static Section wholeWay(RouteVersion version, String category, Instant at) {
		Stop first = version.stops().getFirst();
		Stop last = version.stops().getLast();
		return new Section(version.route().id(), version.route().directionType(), version.route().originCommunityId(),
				category, first.placeId(), last.placeId(), last.offsetM() - first.offsetM(),
				last.typicalOffsetS() - first.typicalOffsetS(), at);
	}

	private static PublicRoute view(RouteVersion version, List<Optional<Price>> prices) {
		List<Stop> stops = version.stops();
		return new PublicRoute(version.route().code(), version.route().nameEn(), version.route().nameAm(),
				version.route().directionType(),
				Math.round((stops.getLast().typicalOffsetS() - stops.getFirst().typicalOffsetS()) / 60f),
				prices.stream()
					.flatMap(Optional::stream)
					.map(Price::payable)
					.min(Comparator.comparingLong(Money::amountMinor))
					.orElse(null),
				stops.stream().map(stop -> new PublicStop(stop.nameEn(), stop.nameAm())).toList());
	}

	@Schema(name = "PublicRoute")
	public record PublicRoute(String code, String nameEn, String nameAm,
			@Schema(allowableValues = { "OUTBOUND", "RETURN", "OTHER" }) String direction,
			@Schema(description = "Typical minutes from the first stop to the last") int minutes,
			@Schema(nullable = true, description = "One seat for the whole way in the cheapest vehicle category, "
					+ "with taxes and fees; absent when no fare is in effect") Money fareFrom,
			@Schema(description = "In route order") List<PublicStop> stops) {
	}

	@Schema(name = "PublicStop")
	public record PublicStop(String nameEn, String nameAm) {
	}

}
