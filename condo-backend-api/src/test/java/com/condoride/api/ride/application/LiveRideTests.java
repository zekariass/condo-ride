package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.RuleChanges;
import com.condoride.api.StaffTokens;
import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Following one ride, and all of them for operations (API specification §2.3, §2.9.6). */
class LiveRideTests extends RunningRideTest {

	@Test
	void theDriverAndPassengersFollowTheRideAndNobodyElse() throws Exception {
		UUID ride = started(600);
		UUID passenger = UUID.randomUUID();
		when(passengers.mayFollow(ride, passenger)).thenReturn(true);
		reported(ride, point(3500, Instant.now()));

		live(ride, bearer(passenger)).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("IN_PROGRESS"))
			.andExpect(jsonPath("$.startedAt").exists())
			.andExpect(jsonPath("$.serverTime").exists())
			.andExpect(jsonPath("$.position.stale").value(false))
			.andExpect(jsonPath("$.position.headingDeg").doesNotExist())
			.andExpect(jsonPath("$.stops.length()").value(5))
			.andExpect(jsonPath("$.stops[1].passed").value(true))
			.andExpect(jsonPath("$.stops[1].eta").doesNotExist())
			.andExpect(jsonPath("$.stops[1].waitsUntil").exists())
			.andExpect(jsonPath("$.stops[2].nameAm").value("ፌርማታ 2"))
			.andExpect(jsonPath("$.stops[2].location.lat").value(LAT))
			.andExpect(jsonPath("$.stops[2].plannedAt").exists())
			.andExpect(jsonPath("$.stops[2].eta").exists())
			.andExpect(jsonPath("$.stops[2].approximate").value(true))
			.andExpect(jsonPath("$.stops[2].arrivedAt").doesNotExist());
		live(ride, driver.bearer()).andExpect(status().isOk());

		live(ride, bearer(UUID.randomUUID())).andExpect(status().isNotFound());
		live(ride, fixtures.driver().bearer()).andExpect(status().isNotFound());
		live(UUID.randomUUID(), bearer(passenger)).andExpect(status().isNotFound());
		mvc.perform(get("/v1/rides/" + ride + "/live")).andExpect(status().isUnauthorized());
	}

	@Test
	void staffDecideHowLongDriversWait() throws Exception {
		UUID ride = started(600);
		reported(ride, point(3500, Instant.now()));
		String usual = RideFixtures.body(live(ride, driver.bearer()).andExpect(jsonPath("$.waitMinutes").value(3)));
		try {
			new RuleChanges(mvc, db, tokens).change("waiting", 1, Map.of("CAR", 7, "MINIVAN", 3, "MINIBUS", 5));
			String longer = RideFixtures.body(live(ride, driver.bearer()).andExpect(jsonPath("$.waitMinutes").value(7)));
			String path = "$.stops[1].waitsUntil";
			assertThat(Instant.parse(JsonPath.read(longer, path)))
				.isEqualTo(Instant.parse(JsonPath.read(usual, path)).plusSeconds(4 * 60));
		}
		finally {
			RuleChanges.forget(db);
		}
	}

	@Test
	void beforeAndAfterTheRideThereIsNoPosition() throws Exception {
		UUID ride = ride(120);
		live(ride, driver.bearer()).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PUBLISHED"))
			.andExpect(jsonPath("$.position").doesNotExist())
			.andExpect(jsonPath("$.stops[4].approximate").value(true));

		driver = fixtures.driver();
		UUID done = started(60);
		reported(done, point(500, Instant.now()));
		tx.executeWithoutResult(status -> runs.complete(done, driver.id(), Instant.now()));
		live(done, driver.bearer()).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.position").doesNotExist())
			.andExpect(jsonPath("$.stops").isEmpty());
	}

	@Test
	void pollingIsRateLimited() throws Exception {
		String somebody = bearer(UUID.randomUUID());
		for (int i = 0; i < 60; i++) {
			live(UUID.randomUUID(), somebody).andExpect(status().isNotFound());
		}
		live(UUID.randomUUID(), somebody).andExpect(status().isTooManyRequests());
	}

	@Test
	void operationsPageThroughRides() throws Exception {
		UUID first = ride(300);
		driver = fixtures.driver();
		UUID second = ride(400);
		String filter = "/admin/v1/rides?routeId=" + route.id();
		String page = RideFixtures.body(staff("OPERATIONS_MANAGER", filter + "&limit=1").andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].id").value(second.toString()))
			.andExpect(jsonPath("$.items[0].driver.firstName").value("Abel"))
			.andExpect(jsonPath("$.items[0].vehicle.plate").value(Matchers.startsWith("3 AA ")))
			.andExpect(jsonPath("$.items[0].seatsTotal").value(4)));
		staff("PLATFORM_ADMIN", filter + "&limit=1&cursor=" + JsonPath.<String>read(page, "$.nextCursor"))
			.andExpect(jsonPath("$.items[0].id").value(first.toString()))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
		staff("PLATFORM_ADMIN", filter + "&from=" + Instant.now().plusSeconds(350 * 60))
			.andExpect(jsonPath("$.items[*].id").value(second.toString()));
		staff("PLATFORM_ADMIN", filter + "&to=" + Instant.now().plusSeconds(350 * 60))
			.andExpect(jsonPath("$.items[*].id").value(first.toString()));
		staff("PLATFORM_ADMIN", filter + "&status=IN_PROGRESS").andExpect(jsonPath("$.items").isEmpty());
		staff("PLATFORM_ADMIN", "/admin/v1/rides?routeId=" + UUID.randomUUID()).andExpect(jsonPath("$.items").isEmpty());
		staff("PLATFORM_ADMIN", "/admin/v1/rides?cursor=nonsense").andExpect(status().isBadRequest());
	}

	@Test
	void operationsSeeWhatNeedsAttention() throws Exception {
		UUID fine = started(900);
		reported(fine, point(3500, Instant.now()));
		driver = fixtures.driver();
		UUID silent = started(900);
		driver = fixtures.driver();
		UUID late = ride(5);
		step(late, "ready").andExpect(status().isOk());
		departsIn(late, -11);
		driver = fixtures.driver();
		UUID overdue = started(900);
		departsIn(overdue, -4 * 60);

		String rides = RideFixtures.body(staff("OPERATIONS_MANAGER", "/admin/v1/rides/live").andExpect(status().isOk()));
		assertThat(attention(rides, fine)).isEmpty();
		assertThat(attention(rides, silent)).containsExactly("STALE_POSITION");
		assertThat(attention(rides, late)).containsExactly("LATE_START");
		assertThat(attention(rides, overdue)).containsExactly("OVERDUE");
		assertThat(JsonPath.<List<Integer>>read(rides, item(fine) + ".nextStop.seq")).containsExactly(2);
		assertThat(JsonPath.<List<Object>>read(rides, item(fine) + ".position")).hasSize(1);
		assertThat(JsonPath.<List<Integer>>read(rides, item(late) + ".delayMinutes").getFirst()).isBetween(10, 12);
		assertThat(rides).doesNotContain("Tesfaye", "+251");
	}

	@Test
	void onlyOperationsReadRides() throws Exception {
		for (String path : List.of("/admin/v1/rides", "/admin/v1/rides/live")) {
			staff("FINANCE_OFFICER", path).andExpect(status().isForbidden());
			mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, driver.bearer())).andExpect(status().isUnauthorized());
		}
	}

	private ResultActions staff(String role, String path) throws Exception {
		return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, new StaffTokens(db, tokens).staffToken(role)));
	}

	private static String item(UUID ride) {
		return "$.items[?(@.ride.id == '" + ride + "')]";
	}

	private static List<String> attention(String rides, UUID ride) {
		return JsonPath.read(rides, item(ride) + ".attention");
	}

}
