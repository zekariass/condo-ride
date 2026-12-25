package com.condoride.api.geo.infrastructure;

import java.util.List;

import com.condoride.api.IntegrationTest;
import com.condoride.api.geo.application.CommunityService;
import com.condoride.api.geo.application.PlaceMatch;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.geo.application.RouteViews.RouteSummary;
import com.condoride.api.geo.domain.RouteStatus;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/** The W-15 dev seed: only under the local profile, idempotent, built through the real services. */
@IntegrationTest
class DevGeoSeedTests {

	@Autowired
	ApplicationContext context;

	@Autowired
	CommunityService communities;

	@Autowired
	PlaceService places;

	@Autowired
	RouteService routes;

	@Autowired
	PlaceStore placeStore;

	@Test
	void isNotABeanOutsideTheLocalProfile() {
		assertThat(context.getBeanNamesForType(DevGeoSeed.class)).isEmpty();
	}

	@Test
	void seedsLinkedRoutePairsAndRunningItAgainChangesNothing() {
		DevGeoSeed seed = new DevGeoSeed(communities, places, routes, placeStore);
		seed.seed();
		List<RouteSummary> first = seeded();
		seed.seed();
		List<RouteSummary> second = seeded();

		assertThat(first).extracting(RouteSummary::code).containsExactly("R-03", "R-07", "R-12", "R-15");
		assertThat(second).isEqualTo(first);
		assertThat(communities.listAll()).filteredOn(c -> List.of("ayat", "cmc", "summit").contains(c.slug()))
			.hasSize(3);

		RouteSummary r12 = byCode(first, "R-12");
		RouteSummary r07 = byCode(first, "R-07");
		assertThat(r12.reverseRouteId()).isEqualTo(r07.id());
		assertThat(r07.reverseRouteId()).isEqualTo(r12.id());
		assertThat(byCode(first, "R-15").reverseRouteId()).isEqualTo(byCode(first, "R-03").id());
		assertThat(first).allSatisfy(route -> {
			assertThat(route.status()).isEqualTo(RouteStatus.ACTIVE);
			assertThat(route.stopCount()).isEqualTo(4);
			assertThat(route.currentVersion().version()).isEqualTo(1);
		});
		RouteDetail detail = routes.get(r12.id());
		assertThat(detail.serviceWindows()).hasSize(6);
		assertThat(detail.locations().getFirst().place().nameAm()).isEqualTo("አያት መናኸሪያ");
		assertThat(places.search("Megenagna Adebabay", null, null, null, 100)).extracting(PlaceMatch::nameEn)
			.contains("Megenagna");
	}

	private List<RouteSummary> seeded() {
		return routes.list(null, null)
			.stream()
			.filter(route -> List.of("R-12", "R-07", "R-15", "R-03").contains(route.code()))
			.toList();
	}

	private static RouteSummary byCode(List<RouteSummary> routes, String code) {
		return routes.stream().filter(route -> route.code().equals(code)).findFirst().orElseThrow();
	}

}
