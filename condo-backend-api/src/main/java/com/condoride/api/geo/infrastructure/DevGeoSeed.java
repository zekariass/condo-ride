package com.condoride.api.geo.infrastructure;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.geo.application.Actor;
import com.condoride.api.geo.application.CommunityService;
import com.condoride.api.geo.application.CommunityView;
import com.condoride.api.geo.application.GeoCommands.AliasInput;
import com.condoride.api.geo.application.GeoCommands.LocationInput;
import com.condoride.api.geo.application.GeoCommands.NewCommunity;
import com.condoride.api.geo.application.GeoCommands.NewPlace;
import com.condoride.api.geo.application.GeoCommands.NewRoute;
import com.condoride.api.geo.application.GeoCommands.NewVersion;
import com.condoride.api.geo.application.GeoCommands.PlaceChanges;
import com.condoride.api.geo.application.GeoCommands.RouteChanges;
import com.condoride.api.geo.application.GeoCommands.ServiceWindowInput;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.RouteSummary;
import com.condoride.api.geo.domain.GeoTypes.CommunityStatus;
import com.condoride.api.geo.domain.GeoTypes.DirectionType;
import com.condoride.api.geo.domain.GeoTypes.MembershipMode;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import com.condoride.api.geo.domain.RouteStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Development seed (W-15): sample communities, places and the routes R-12/R-07 and R-15/R-03, loaded only under the
 * {@code local} profile through the real application services (so the rules and the audit log apply). It is
 * idempotent: communities are matched by slug, places by English name, routes by code; anything present is kept.
 *
 * <p><b>All coordinates are SAMPLES</b> placed roughly where these areas are in Addis Ababa. They are not surveyed
 * boarding points; the real gazetteer comes from Phase 0 (D-02).
 */
@Component
@Profile("local")
class DevGeoSeed implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(DevGeoSeed.class);

	private static final Actor SYSTEM = Actor.system();

	private final CommunityService communities;

	private final PlaceService places;

	private final RouteService routes;

	private final PlaceStore placeStore;

	DevGeoSeed(CommunityService communities, PlaceService places, RouteService routes, PlaceStore placeStore) {
		this.communities = communities;
		this.places = places;
		this.routes = routes;
		this.placeStore = placeStore;
	}

	@Override
	public void run(ApplicationArguments args) {
		seed();
	}

	void seed() {
		Map<String, UUID> community = new HashMap<>();
		community.put("ayat", community("ayat", "Ayat", "አያት", "Yeka", 9.0205, 38.8790));
		community.put("cmc", community("cmc", "CMC", "ሲኤምሲ", "Yeka", 9.0215, 38.8420));
		community.put("summit", community("summit", "Summit", "ሰሚት", "Bole", 8.9985, 38.8550));

		Map<String, UUID> place = new HashMap<>();
		place.put("ayat", place(PlaceType.HUB, community.get("ayat"), "Ayat Hub", "አያት መናኸሪያ", "Yeka", 9.0207, 38.8786,
				"Gather at the main gate of Ayat condominium, by the roundabout.", "በአያት ኮንዶሚኒየም ዋናው በር፣ አደባባዩ አጠገብ ይጠብቁ።",
				List.of(alias("Ayat", "am-Latn"), alias("Ayat Adebabay", "am-Latn"), alias("አያት አደባባይ", "am"))));
		place.put("cmc", place(PlaceType.HUB, community.get("cmc"), "CMC Hub", "ሲኤምሲ መናኸሪያ", "Yeka", 9.0219, 38.8412,
				"Next to the CMC Michael church junction.", "ከሲኤምሲ ሚካኤል መገንጠያ አጠገብ።",
				List.of(alias("CMC", "en"), alias("CMC Michael", "am-Latn"), alias("ሲ ኤም ሲ", "am"))));
		place.put("summit", place(PlaceType.HUB, community.get("summit"), "Summit Hub", "ሰሚት መናኸሪያ", "Bole", 8.9983,
				38.8556, "At the Summit condominium main entrance.", "በሰሚት ኮንዶሚኒየም ዋናው መግቢያ።",
				List.of(alias("Summit", "en"), alias("Summit Condominium", "en"), alias("Semit", "am-Latn"))));
		place.put("megenagna", place(PlaceType.LANDMARK, null, "Megenagna", "መገናኛ", "Yeka", 9.0200, 38.8020, null,
				null, List.of(alias("Megenagna Adebabay", "am-Latn"), alias("Megenagna Square", "en"),
						alias("Megenagna", "am-Latn"), alias("መገናኛ አደባባይ", "am"))));
		place.put("meskel", place(PlaceType.LANDMARK, null, "Meskel Square", "መስቀል አደባባይ", "Kirkos", 9.0108, 38.7613,
				null, null, List.of(alias("Meskel Adebabay", "am-Latn"), alias("Mesqel Square", "en"),
						alias("Maskal Square", "en"))));
		place.put("bole", place(PlaceType.DESTINATION, null, "Bole Medhane Alem", "ቦሌ መድኃኔ ዓለም", "Bole", 8.9957, 38.7869,
				null, null, List.of(alias("Bole", "en"), alias("Bole Medhanialem", "am-Latn"), alias("ቦሌ", "am"))));
		place.put("piassa", place(PlaceType.DESTINATION, null, "Piassa", "ፒያሳ", "Arada", 9.0352, 38.7520, null, null,
				List.of(alias("Piazza", "en"), alias("Piyasa", "am-Latn"), alias("Arada", "am-Latn"))));

		UUID r12 = route("R-12", "Ayat – Meskel Square", "አያት – መስቀል አደባባይ", community.get("ayat"),
				DirectionType.OUTBOUND,
				List.of(stop(place.get("ayat"), true, false), stop(place.get("cmc"), true, true),
						stop(place.get("megenagna"), false, true), stop(place.get("meskel"), false, true)),
				morning());
		UUID r07 = route("R-07", "Meskel Square – Ayat", "መስቀል አደባባይ – አያት", community.get("ayat"),
				DirectionType.RETURN,
				List.of(stop(place.get("meskel"), true, false), stop(place.get("megenagna"), true, true),
						stop(place.get("cmc"), false, true), stop(place.get("ayat"), false, true)),
				evening());
		UUID r15 = route("R-15", "Summit – Piassa", "ሰሚት – ፒያሳ", community.get("summit"), DirectionType.OUTBOUND,
				List.of(stop(place.get("summit"), true, false), stop(place.get("bole"), true, true),
						stop(place.get("meskel"), false, true), stop(place.get("piassa"), false, true)),
				morning());
		UUID r03 = route("R-03", "Piassa – Summit", "ፒያሳ – ሰሚት", community.get("summit"), DirectionType.RETURN,
				List.of(stop(place.get("piassa"), true, false), stop(place.get("meskel"), true, true),
						stop(place.get("bole"), false, true), stop(place.get("summit"), false, true)),
				evening());
		linkReverse(r12, r07);
		linkReverse(r15, r03);
		log.info("Dev geo seed ready: 3 communities, 7 places, routes R-12/R-07 and R-15/R-03 (sample coordinates)");
	}

	private UUID community(String slug, String nameEn, String nameAm, String subcity, double lat, double lng) {
		return communities.listAll()
			.stream()
			.filter(c -> c.slug().equals(slug))
			.map(CommunityView::id)
			.findFirst()
			.orElseGet(() -> communities.create(SYSTEM, new NewCommunity(slug, nameEn, nameAm, subcity, null,
					new LatLng(lat, lng), CommunityStatus.PILOT, MembershipMode.OPEN)).id());
	}

	/** Creates the place, passes its compliance check and allows pickup and drop-off. */
	private UUID place(PlaceType type, UUID communityId, String nameEn, String nameAm, String subcity, double lat,
			double lng, String instructionsEn, String instructionsAm, List<AliasInput> aliases) {
		PlaceView existing = placeStore.findByName(nameEn, communityId).orElse(null);
		if (existing != null) {
			return existing.id();
		}
		PlaceView created = places.create(SYSTEM, new NewPlace(type, communityId, nameEn, nameAm, instructionsEn,
				instructionsAm, subcity, null, new LatLng(lat, lng), false, true, null, aliases));
		places.checkCompliance(SYSTEM, created.id(), "Dev seed: sample place, not a surveyed stop");
		places.update(SYSTEM, created.id(),
				new PlaceChanges(null, null, null, null, null, null, null, null, null, true, true, null));
		return created.id();
	}

	private UUID route(String code, String nameEn, String nameAm, UUID communityId, DirectionType direction,
			List<LocationInput> stops, List<ServiceWindowInput> windows) {
		RouteSummary existing = routes.list(null, null)
			.stream()
			.filter(r -> r.code().equals(code))
			.findFirst()
			.orElse(null);
		if (existing != null) {
			return existing.id();
		}
		UUID id = routes.create(SYSTEM, new NewRoute(code, nameEn, nameAm, communityId, direction)).id();
		routes.createVersion(SYSTEM, id, new NewVersion(stops, null));
		routes.replaceServiceWindows(SYSTEM, id, windows);
		routes.update(SYSTEM, id, new RouteChanges(null, null, null, RouteStatus.ACTIVE));
		return id;
	}

	private void linkReverse(UUID route, UUID reverse) {
		if (!reverse.equals(routes.get(route).reverseRouteId())) {
			routes.setReverse(SYSTEM, route, reverse);
		}
	}

	private static AliasInput alias(String alias, String lang) {
		return new AliasInput(alias, lang);
	}

	private static LocationInput stop(UUID placeId, boolean pickup, boolean dropoff) {
		return new LocationInput(placeId, pickup, dropoff);
	}

	/** Monday to Saturday, 06:00–10:00. */
	private static List<ServiceWindowInput> morning() {
		return weekdays("06:00", "10:00");
	}

	/** Monday to Saturday, 16:00–20:30. */
	private static List<ServiceWindowInput> evening() {
		return weekdays("16:00", "20:30");
	}

	private static List<ServiceWindowInput> weekdays(String start, String end) {
		List<ServiceWindowInput> windows = new ArrayList<>();
		for (int day = 1; day <= 6; day++) {
			windows.add(new ServiceWindowInput(day, start, end));
		}
		return windows;
	}

}
