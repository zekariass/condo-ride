package com.condoride.api.pricing;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.condoride.api.geo.application.Actor;
import com.condoride.api.geo.application.CommunityService;
import com.condoride.api.geo.application.GeoCommands.LocationInput;
import com.condoride.api.geo.application.GeoCommands.NewCommunity;
import com.condoride.api.geo.application.GeoCommands.NewPlace;
import com.condoride.api.geo.application.GeoCommands.NewRoute;
import com.condoride.api.geo.application.GeoCommands.NewVersion;
import com.condoride.api.geo.application.GeoCommands.PlaceChanges;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.Location;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.geo.domain.GeoTypes.DirectionType;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import org.jooq.DSLContext;

/**
 * A route and a vehicle category of their own for each test, because fares of one scope would otherwise carry over from
 * test to test in the shared database.
 */
class PricingFixture {

	private static final AtomicInteger SEQUENCE = new AtomicInteger();

	private static final Actor SYSTEM = Actor.system();

	private final CommunityService communities;

	private final PlaceService places;

	private final RouteService routes;

	private final DSLContext db;

	PricingFixture(CommunityService communities, PlaceService places, RouteService routes, DSLContext db) {
		this.communities = communities;
		this.places = places;
		this.routes = routes;
		this.db = db;
	}

	static String unique() {
		return Long.toString(System.nanoTime() % 1_000_000_000L, 36) + SEQUENCE.incrementAndGet();
	}

	/** Hub (pickup) → middle (both) → square (drop-off) → end (drop-off), direction RETURN. */
	RouteDetail route() {
		String name = unique();
		UUID community = communities
			.create(SYSTEM, new NewCommunity("p-" + name, "P " + name, "ፒ", null, null, new LatLng(9.02, 38.80), null, null))
			.id();
		List<LocationInput> stops = List.of(new LocationInput(place("Hub " + name, 9.0207, 38.8786), true, false),
				new LocationInput(place("Middle " + name, 9.0219, 38.8412), true, true),
				new LocationInput(place("Square " + name, 9.0200, 38.8020), false, true),
				new LocationInput(place("End " + name, 9.0108, 38.7613), false, true));
		UUID id = routes
			.create(SYSTEM, new NewRoute("P-" + name.toUpperCase(), "P " + name, "ፒ", community, DirectionType.RETURN))
			.id();
		return routes.createVersion(SYSTEM, id, new NewVersion(stops, null));
	}

	/** A new version of the route with these of its stops, in this order. */
	RouteDetail reorder(RouteDetail route, int... seqs) {
		List<LocationInput> stops = Arrays.stream(seqs).mapToObj(seq -> {
			Location stop = route.locations().get(seq);
			return new LocationInput(stop.placeId(), stop.pickupAllowed(), stop.dropoffAllowed());
		}).toList();
		return routes.createVersion(SYSTEM, route.id(), new NewVersion(stops, null));
	}

	String category() {
		String code = "T" + unique().toUpperCase();
		db.execute("INSERT INTO fleet.vehicle_categories (code, name_en, name_am, default_max_seats) VALUES (?, 'T', 'ቲ', 4)",
				code);
		return code;
	}

	/** Other tests count the active categories. */
	void hideCategories() {
		db.execute("UPDATE fleet.vehicle_categories SET active = false WHERE code NOT IN ('CAR', 'MINIVAN', 'MINIBUS')");
	}

	UUID passenger() {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164) VALUES (?, ?)", id,
				"+2519" + String.format("%08d", Math.floorMod(id.getMostSignificantBits(), 100_000_000L)));
		return id;
	}

	private UUID place(String nameEn, double lat, double lng) {
		UUID id = places.create(SYSTEM, new NewPlace(PlaceType.STOP, null, nameEn, "ቦታ", null, null, null, null,
				new LatLng(lat, lng), false, true, null, null)).id();
		places.checkCompliance(SYSTEM, id, "test");
		places.update(SYSTEM, id, new PlaceChanges(null, null, null, null, null, null, null, null, null, true, true, null));
		return id;
	}

}
