package com.condoride.api.demand.application;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.condoride.api.IntegrationTest;
import com.condoride.api.demand.QueryCount;
import com.condoride.api.demand.application.DemandFixtures.Passenger;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideFixtures;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.condoride.api.ride.application.RideFixtures.addis;
import static com.condoride.api.ride.application.RideFixtures.morning;
import static com.condoride.api.ride.application.RideFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Saved routes and route alerts over HTTP (API specification §3.4). */
@IntegrationTest
class SavedRouteTests {

	private static final String PATH = "/v1/me/saved-routes";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	QueryCount queries;

	private DemandFixtures demand;

	private Passenger hana;

	@BeforeEach
	void setUp() {
		demand = new DemandFixtures(mvc, db, tokens);
		hana = demand.passenger();
	}

	@Test
	void aNewRouteHasDefaultsAndAVersion() throws Exception {
		create(demand.alert(0, 4, 31, "06:30", "08:00", null)).andExpect(status().isCreated())
			.andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
			.andExpect(header().string(HttpHeaders.LOCATION, startsWith(PATH + "/")))
			.andExpect(jsonPath("$.origin.placeId").value(demand.stop(0).toString()))
			.andExpect(jsonPath("$.origin.nameEn").value("Stop 0"))
			.andExpect(jsonPath("$.destination.nameAm").value("ፌርማታ 4"))
			.andExpect(jsonPath("$.daysOfWeek").value(31))
			.andExpect(jsonPath("$.windowStart").value("06:30"))
			.andExpect(jsonPath("$.windowEnd").value("08:00"))
			.andExpect(jsonPath("$.seats").value(1))
			.andExpect(jsonPath("$.maxWalkMeters").value(500))
			.andExpect(jsonPath("$.alertsEnabled").value(true))
			.andExpect(jsonPath("$.nextRides").doesNotExist())
			.andExpect(jsonPath("$.version").value(0));
		create(demand.alert(1, 4, 1, "00:00", "23:59", "\"seats\":2,\"maxWalkMeters\":0,\"alertsEnabled\":false"))
			.andExpect(status().isCreated());
		list().andExpect(jsonPath("$[*].origin.nameEn", contains("Stop 0", "Stop 1")))
			.andExpect(jsonPath("$[1].maxWalkMeters").value(0))
			.andExpect(jsonPath("$[1].nextRides").doesNotExist());
		mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
	}

	@Test
	void whatMakesNoSenseIsRefused() throws Exception {
		invalid(demand.alert(0, 0, 31, "06:30", "08:00", null), "destinationPlaceId");
		invalid(demand.alert(0, 4, 31, "08:00", "08:00", null), "windowEnd");
		invalid(demand.alert(0, 4, 31, "23:00", "01:00", null), "windowEnd");
		invalid(demand.alert(0, 4, 31, "24:00", "08:00", null), "windowStart");
		invalid(demand.alert(0, 4, 0, "06:30", "08:00", null), "daysOfWeek");
		invalid(demand.alert(0, 4, 128, "06:30", "08:00", null), "daysOfWeek");
		invalid(demand.alert(0, 4, 31, "06:30", "08:00", "\"seats\":0"), "seats");
		invalid(demand.alert(0, 4, 31, "06:30", "08:00", "\"maxWalkMeters\":2001"), "maxWalkMeters");
		invalid(DemandFixtures.alert(UUID.randomUUID(), demand.stop(4), 31, "06:30", "08:00", null), "originPlaceId");
		close(demand.stop(4));
		invalid(demand.alert(0, 4, 31, "06:30", "08:00", null), "destinationPlaceId");
		list().andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void aChangeNeedsTheCurrentVersionWhenOneIsSent() throws Exception {
		UUID id = demand.saved(hana, demand.alert(0, 4, 31, "06:30", "08:00", null));
		change(hana, id, "{\"windowEnd\":\"09:00\"}", "\"0\"").andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
			.andExpect(jsonPath("$.windowStart").value("06:30"))
			.andExpect(jsonPath("$.windowEnd").value("09:00"))
			.andExpect(jsonPath("$.version").value(1));
		change(hana, id, "{\"seats\":2}", "\"0\"").andExpect(status().isPreconditionFailed());
		change(hana, id, "{\"seats\":2}", null).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
		change(hana, id, "{\"windowStart\":\"09:00\"}", null).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("windowEnd"));
		change(hana, id, "{\"originPlaceId\":\"" + demand.stop(4) + "\"}", null).andExpect(status().isBadRequest());
		send(get(PATH + "/" + id)).andExpect(jsonPath("$.version").value(2))
			.andExpect(jsonPath("$.seats").value(2))
			.andExpect(header().string(HttpHeaders.ETAG, not("\"2\"")));
	}

	@Test
	void anAlertToAClosedPlaceCanBeTurnedOff() throws Exception {
		UUID id = demand.saved(hana, demand.alert(0, 4, 31, "06:30", "08:00", null));
		close(demand.stop(4));
		change(hana, id, "{\"alertsEnabled\":false}", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.alertsEnabled").value(false));
		list().andExpect(jsonPath("$[0].destination.nameEn").value("Stop 4"));
	}

	@Test
	void somebodyElsesRouteDoesNotExist() throws Exception {
		UUID id = demand.saved(hana, demand.alert(0, 4, 31, "06:30", "08:00", null));
		Passenger other = demand.passenger();
		demand.send(other, get(PATH + "/" + id), "").andExpect(status().isNotFound());
		change(other, id, "{\"seats\":2}", null).andExpect(status().isNotFound());
		demand.send(other, delete(PATH + "/" + id), "").andExpect(status().isNoContent());
		demand.send(other, get(PATH), "").andExpect(jsonPath("$.length()").value(0));

		send(get(PATH + "/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));
		send(delete(PATH + "/" + id)).andExpect(status().isNoContent());
		send(delete(PATH + "/" + id)).andExpect(status().isNoContent());
		send(get(PATH + "/" + id)).andExpect(status().isNotFound());
		// The same way is not somebody's: two passengers can save it.
		demand.saved(hana, demand.alert(0, 4, 31, "06:30", "08:00", null));
		demand.saved(other, demand.alert(0, 4, 31, "06:30", "08:00", null));
	}

	@Test
	void theSameWayIsSavedOnce() throws Exception {
		String way = demand.alert(0, 4, 31, "06:30", "08:00", null);
		List<Integer> answers = RideFixtures.together(Collections.nCopies(4,
				(Callable<Integer>) () -> create(way).andReturn().getResponse().getStatus()));
		assertThat(answers).containsExactlyInAnyOrder(201, 409, 409, 409);
		create(demand.alert(0, 4, 31, "06:30", "08:00", "\"seats\":3")).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		UUID other = demand.saved(hana, demand.alert(0, 4, 15, "06:30", "08:00", null));
		change(hana, other, "{\"daysOfWeek\":31}", null).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		// A change that leaves the way as it is does not collide with itself.
		change(hana, other, "{\"daysOfWeek\":15,\"seats\":2}", null).andExpect(status().isOk());
	}

	@Test
	void thereAreAtMostTwenty() throws Exception {
		for (int i = 0; i < 18; i++) {
			demand.saved(hana, minutes(i));
		}
		List<Callable<Integer>> more = new ArrayList<>();
		for (int i = 18; i < 23; i++) {
			String alert = minutes(i);
			more.add(() -> create(alert).andReturn().getResponse().getStatus());
		}
		assertThat(RideFixtures.together(more)).containsExactlyInAnyOrder(201, 201, 409, 409, 409);
		list().andExpect(jsonPath("$.length()").value(20));
		create(minutes(30)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"))
			.andExpect(jsonPath("$.detail", containsString("20")));
	}

	@Test
	void theNextRidesAreThoseOfBrowseOnTheNextDay() throws Exception {
		int tomorrow = SavedRoute.bit(today().plusDays(1));
		demand.published(demand.rides.driver(), morning(1), 1);
		demand.published(demand.rides.driver(), morning(1).plusSeconds(3600), 3);
		demand.published(demand.rides.driver(), morning(1).plusSeconds(3660), 3);
		demand.published(demand.rides.driver(), morning(2), 3);
		demand.saved(hana, demand.alert(0, 4, tomorrow, "07:00", "08:00", null));
		demand.saved(hana, demand.alert(0, 4, tomorrow, "07:00", "08:01", "\"seats\":2"));
		demand.saved(hana, demand.alert(4, 0, tomorrow, "07:00", "08:00", null));
		demand.saved(hana, demand.alert(0, 4, tomorrow, "06:00", "08:00", "\"alertsEnabled\":false"));
		list().andExpect(jsonPath("$[*].nextRides.count", contains(2, 2, 0)))
			.andExpect(jsonPath("$[0].nextRides.day").value(today().plusDays(1).toString()))
			.andExpect(jsonPath("$[3].nextRides").doesNotExist());
	}

	@Test
	void daysBeginAndEndAtMidnightInAddisAbaba() throws Exception {
		demand.published(demand.rides.driver(), addis(today().plusDays(2), "00:00"), 3);
		demand.published(demand.rides.driver(), addis(today().plusDays(1), "23:59"), 3);
		demand.saved(hana, demand.alert(0, 4, SavedRoute.bit(today().plusDays(1)), "23:00", "23:59", null));
		demand.saved(hana, demand.alert(0, 4, SavedRoute.bit(today().plusDays(2)), "00:00", "00:30", null));
		demand.saved(hana, demand.alert(0, 4, SavedRoute.bit(today().plusDays(1)), "00:00", "00:30", null));
		list().andExpect(jsonPath("$[*].nextRides.count", contains(1, 1, 0)))
			.andExpect(jsonPath("$[*].nextRides.day", contains(today().plusDays(1).toString(),
					today().plusDays(2).toString(), today().plusDays(1).toString())));
	}

	@Test
	void twentyAlertsTakeFewStatements() throws Exception {
		demand.published(demand.rides.driver(), morning(1), 3);
		demand.saved(hana, minutes(0));
		int one = queries.of(this::list);
		for (int i = 1; i < 20; i++) {
			demand.saved(hana, minutes(i));
		}
		int twenty = queries.of(() -> list().andExpect(jsonPath("$[19].nextRides.count").value(1)));
		// The two searches, and whether what was found can be paid online.
		assertThat(twenty - one).isLessThanOrEqualTo(3 * 19);
		assertThat(one).isLessThanOrEqualTo(25);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	/** Tomorrow morning, each with another end. */
	private String minutes(int i) {
		return demand.alert(0, 4, SavedRoute.bit(today().plusDays(1)), "06:00", "08:%02d".formatted(i), null);
	}

	private void close(UUID place) {
		db.execute("UPDATE geo.places SET status = 'RETIRED' WHERE id = ?", place);
	}

	private void invalid(String alert, String field) throws Exception {
		create(alert).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[*].field", contains(field)));
	}

	private ResultActions create(String alert) throws Exception {
		return demand.send(hana, post(PATH), alert);
	}

	private ResultActions list() throws Exception {
		return send(get(PATH)).andExpect(status().isOk());
	}

	private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
		return demand.send(hana, request, "");
	}

	private ResultActions change(Passenger who, UUID id, String json, String ifMatch) throws Exception {
		var request = patch(PATH + "/" + id);
		if (ifMatch != null) {
			request.header(HttpHeaders.IF_MATCH, ifMatch);
		}
		return demand.send(who, request, json);
	}

}
