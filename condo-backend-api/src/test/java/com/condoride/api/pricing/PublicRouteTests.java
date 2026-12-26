package com.condoride.api.pricing;

import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.geo.application.CommunityService;
import com.condoride.api.geo.application.GeoCommands.RouteChanges;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.geo.domain.RouteStatus;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.pricing.application.Actor;
import com.condoride.api.pricing.application.CommissionRules;
import com.condoride.api.pricing.application.FareTables;
import com.condoride.api.pricing.application.PricingCommands.CommissionRuleInput;
import com.condoride.api.pricing.application.PricingCommands.FareTableEntryInput;
import com.condoride.api.pricing.application.PricingCommands.FareTableInput;
import com.condoride.api.pricing.application.PricingCommands.ScopeType;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code GET /public/v1/routes} (API specification §2.7): what the website shows to people without an account. */
@IntegrationTest
class PublicRouteTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	FareTables fareTables;

	@Autowired
	CommissionRules commissionRules;

	@Autowired
	CommunityService communities;

	@Autowired
	PlaceService places;

	@Autowired
	RouteService routes;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	PricingFixture fixture;

	RouteDetail route;

	@BeforeEach
	void setUp() {
		fixture = new PricingFixture(communities, places, routes, db);
		route = fixture.route();
	}

	@AfterEach
	void hideCategories() {
		fixture.hideCategories();
	}

	@Test
	void everybodySeesActiveRoutesWithTheirStopsAndTheLowestFare() throws Exception {
		change(RouteStatus.ACTIVE);
		fare(fixture.category(), 900);
		fare(fixture.category(), 700);

		String body = mvc.perform(get("/public/v1/routes").header("Origin", "http://localhost:3101"))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "max-age=300, public"))
			.andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3101"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		String path = "$[?(@.code=='" + route.code() + "')]";
		assertThat(JsonPath.<List<Integer>>read(body, path + ".fareFrom.amountMinor")).containsExactly(700);
		assertThat(JsonPath.<List<String>>read(body, path + ".direction")).containsExactly("RETURN");
		assertThat(JsonPath.<List<Integer>>read(body, path + ".minutes").getFirst()).isPositive();
		assertThat(JsonPath.<List<String>>read(body, path + ".stops[*].nameEn"))
			.containsExactlyElementsOf(route.locations().stream().map(stop -> stop.place().nameEn()).toList());
		// Nothing that leads further: neither ids nor positions.
		assertThat(body).doesNotContain(route.id().toString(), "location", "geometry");
	}

	@Test
	void aRouteWithoutAFareIsThereButOneThatDoesNotRunIsNot() throws Exception {
		change(RouteStatus.ACTIVE);
		assertThat(codes()).contains(route.code());
		change(RouteStatus.PAUSED);
		assertThat(codes()).doesNotContain(route.code());
	}

	@Test
	void oneAddressCannotAskWithoutEnd() throws Exception {
		RequestPostProcessor visitor = request -> {
			request.setRemoteAddr("198.51.100.77");
			return request;
		};
		for (int i = 0; i < 120; i++) {
			mvc.perform(get("/public/v1/routes").with(visitor)).andExpect(status().isOk());
		}
		mvc.perform(get("/public/v1/routes").with(visitor))
			.andExpect(status().isTooManyRequests())
			.andExpect(header().exists("Retry-After"));
		mvc.perform(get("/public/v1/routes")).andExpect(status().isOk());
	}

	private List<String> codes() throws Exception {
		return JsonPath.read(mvc.perform(get("/public/v1/routes")).andReturn().getResponse().getContentAsString(),
				"$[*].code");
	}

	private void change(RouteStatus status) {
		routes.update(com.condoride.api.geo.application.Actor.system(), route.id(),
				new RouteChanges(null, null, null, status));
	}

	private void fare(String category, long minor) {
		Actor officer = Actor.officer(new StaffTokens(db, tokens).staff("FINANCE_OFFICER").id());
		Actor approver = Actor.approver(new StaffTokens(db, tokens).staff("FINANCE_APPROVER").id());
		UUID commission = commissionRules
			.create(officer, new CommissionRuleInput(ScopeType.CATEGORY, category, 1000, Money.etb(0), null, null))
			.id();
		commissionRules.submit(officer, commission);
		commissionRules.approve(approver, commission);
		UUID table = fareTables.create(officer, new FareTableInput(route.id(), category, null, null, null,
				List.of(new FareTableEntryInput(route.locations().getFirst().placeId(),
						route.locations().getLast().placeId(), Money.etb(minor)))))
			.id();
		fareTables.submit(officer, table);
		fareTables.approve(approver, table);
	}

}
