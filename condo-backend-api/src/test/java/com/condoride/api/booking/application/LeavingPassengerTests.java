package com.condoride.api.booking.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.TestNumbers;
import com.condoride.api.Traces;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.RepeatApi.Schedule;
import com.condoride.api.identity.application.AccountClosures;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Somebody with trips, words and people of their own leaves (technical design §20.3). */
@IntegrationTest
class LeavingPassengerTests {

	private static final String DELETION = "/v1/me/deletion-request";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	AccountClosures closures;

	private BookingApi api;

	private OnTheWay way;

	private Passenger hana;

	/** What only this test says. */
	private final String mark = "mark" + ThreadLocalRandom.current().nextInt(100_000_000, 999_999_999);

	private final String motherPhone = "7" + TestNumbers.next();

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
		hana = api.passenger();
		db.execute("UPDATE identity.users SET first_name = ?, preferred_language = 'en' WHERE id = ?", "Hana-" + mark,
				hana.id());
	}

	/** They would show up in the tests of the desks. */
	@AfterEach
	void tearDown() {
		for (String table : List.of("incident_texts", "incident_entries")) {
			db.execute("DELETE FROM safety." + table + " WHERE incident_id IN (SELECT id FROM safety.incidents "
					+ "WHERE reporter_user_id = ?)", hana.id());
		}
		db.execute("DELETE FROM safety.incidents WHERE reporter_user_id = ?", hana.id());
		db.execute("DELETE FROM safety.support_entries WHERE case_id IN (SELECT id FROM safety.support_cases "
				+ "WHERE user_id = ?)", hana.id());
		db.execute("DELETE FROM safety.support_cases WHERE user_id = ?", hana.id());
	}

	@Test
	void whatIsOpenComesFirst() throws Exception {
		Published ride = way.today(4);
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		String call = read(api.send(hana, post("/v1/sos"), "{\"rideId\":\"%s\"}".formatted(ride.id()))
			.andExpect(status().isCreated()), "$.id");
		api.send(hana, get(DELETION), "").andExpect(status().isOk())
			.andExpect(jsonPath("$.open", contains("CALL_FOR_HELP", "BOOKED_RIDES")));
		refused(api.send(hana, post(DELETION), ""), 409, "ACCOUNT_IN_USE")
			.andExpect(jsonPath("$.open", contains("CALL_FOR_HELP", "BOOKED_RIDES")));
		// The driver has a ride to finish.
		refused(api.send(OnTheWay.driver(ride), post(DELETION), ""), 409, "ACCOUNT_IN_USE")
			.andExpect(jsonPath("$.open", contains("PLANNED_RIDES")));

		db.execute("UPDATE safety.incidents SET status = 'CLOSED', outcome = 'HELPED', closed_at = now(), "
				+ "taken_at = now(), handled_by = ?, closed_by = ? WHERE id = ?::uuid", staff().id(), staff().id(), call);
		completed(booking);
		api.send(hana, post(DELETION), "").andExpect(status().isOk());
	}

	@Test
	void aBookingAfterTheClosingKeepsTheAccountUntilItIsOver() throws Exception {
		api.send(hana, post(DELETION), "").andExpect(status().isOk());
		// With the access token that was still good for some minutes.
		UUID booking = api.booked(hana, way.today(4), 0, 4, 1);
		Traces.due(db, hana.id());
		closures.eraseDue();
		assertThat(stored()).isEqualTo("CLOSED");
		completed(booking);
		closures.eraseDue();
		assertThat(stored()).isEqualTo("PSEUDONYMISED");
	}

	@Test
	void repeatingBookingsPauseAndEndWithTheAccount() throws Exception {
		RepeatApi repeating = new RepeatApi(mvc, db, tokens);
		Schedule schedule = repeating.schedule(3, 4);
		UUID repeat = repeating.repeated(hana, schedule, RepeatApi.EVERY_DAY);
		db.execute("UPDATE booking.bookings SET status = 'COMPLETED', boarded_at = now(), boarding_method = 'PIN', "
				+ "dropped_off_at = now(), cash_collection_status = 'COLLECTED' WHERE booker_user_id = ?", hana.id());
		api.send(hana, post(DELETION), "").andExpect(status().isOk());
		assertThat(repeat(repeat)).isEqualTo("PAUSED");
		Traces.due(db, hana.id());
		closures.eraseDue();
		assertThat(repeat(repeat)).isEqualTo("ENDED");
	}

	@Test
	void theCopyHasEverythingAndTheErasureLeavesTheTripWithoutThePerson() throws Exception {
		Published ride = way.today(4);
		UUID cancelled = api.booked(hana, ride, 0, 2, 1);
		api.send(hana, post("/v1/bookings/" + cancelled + "/cancel").header("Idempotency-Key", UUID.randomUUID().toString()),
				"{\"previewToken\":\"%s\",\"reason\":\"why-%s\"}".formatted(api.token(hana, cancelled), mark))
			.andExpect(status().isOk());
		UUID booking = api.booked(hana, ride, 0, 4, 2);
		String chat = "/v1/contacts/" + booking + "/messages";
		keyed(chat, "{\"text\":\"wrote-to-the-driver\"}");
		api.send(OnTheWay.driver(ride), post(chat).header("Idempotency-Key", UUID.randomUUID().toString()),
				"{\"text\":\"answered-by-the-driver\"}").andExpect(status().isCreated());
		completed(booking);
		keyed("/v1/bookings/" + booking + "/rating",
				"{\"stars\":4,\"tags\":[\"ON_TIME\"],\"comment\":\"said-%s\"}".formatted(mark));
		api.send(hana, post("/v1/me/saved-routes"), """
				{"originPlaceId":"%s","destinationPlaceId":"%s","daysOfWeek":31,"windowStart":"06:30","windowEnd":"08:00"}"""
			.formatted(ride.places().get(0), ride.places().get(4))).andExpect(status().isCreated());
		api.send(hana, post("/v1/me/trusted-contacts"),
				"{\"name\":\"Mother-%s\",\"phone\":\"0%s\"}".formatted(mark, motherPhone)).andExpect(status().isCreated());
		api.send(hana, post("/v1/rides/smart-search"), """
				{"criteria":{"origin":{"placeId":"%s"},"destination":{"placeId":"%s"},"seats":1}}"""
			.formatted(ride.places().get(0), ride.places().get(4))).andExpect(status().is2xxSuccessful());
		String supportCase = read(keyed("/v1/support-cases",
				"{\"topic\":\"LOST_ITEM\",\"role\":\"PASSENGER\",\"bookingId\":\"%s\",\"message\":\"umbrella\"}".formatted(booking)),
				"$.supportCase.id");
		Staff agent = new StaffTokens(db, tokens).staff("SUPPORT_AGENT");
		staff(agent, post("/admin/v1/support-cases/" + supportCase + "/notes"), "{\"text\":\"between-us\"}");
		new com.condoride.api.notification.StoredMessages(db).to(hana.id());

		String copy = body(api.send(hana, post("/v1/me/data-export"), "").andExpect(status().isOk()));
		assertThat(copy).contains("Hana-" + mark, "why-" + mark, "said-" + mark, "wrote-to-the-driver", "answered-by-the-driver",
				"<h2>Chats with drivers and passengers</h2>", "The driver", "Mother-" + mark, "+251" + motherPhone,
				"umbrella", "On time", "Lost item", "<h2>Bookings</h2>", "<h2>Saved routes and alerts</h2>", "<h2>Searches</h2>",
				"<h2>Messages to you</h2>", "<h2>Message settings</h2>", "<h2>What you agreed to</h2>", "Mon, Tue, Wed, Thu, Fri",
				"06:30")
			.doesNotContain("between-us", "Test Staff", "null");

		String[] traces = { mark, motherPhone, phone().substring(4) };
		api.send(hana, post(DELETION), "").andExpect(status().isOk());
		Traces.due(db, hana.id());
		closures.eraseDue();
		assertThat(stored()).isEqualTo("PSEUDONYMISED");
		assertThat(Traces.of(db, traces)).isEmpty();
		// The driver's stars, the accounts and the statistics keep the trip.
		assertThat(api.storedStatus(booking)).isEqualTo("COMPLETED");
		assertThat(db.fetchValue("SELECT stars::int FROM safety.ratings WHERE rater_user_id = ?", hana.id())).isEqualTo(4);

		// Everybody who meets the trip later still gets an answer.
		way.manifest(ride).andExpect(status().isOk());
		staff(agent, get("/admin/v1/support-cases/" + supportCase), "").andExpect(status().isOk())
			.andExpect(jsonPath("$.reporterPhoneMasked").value("account deleted"));
		staff(agent, get("/admin/v1/support-cases"), "").andExpect(status().isOk());
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private String phone() {
		return db.fetchValue("SELECT phone_e164 FROM identity.users WHERE id = ?", hana.id()).toString();
	}

	private String stored() {
		return db.fetchValue("SELECT status FROM identity.users WHERE id = ?", hana.id()).toString();
	}

	private String repeat(UUID id) {
		return db.fetchValue("SELECT status FROM booking.recurring_seat_bookings WHERE id = ?", id).toString();
	}

	private void completed(UUID booking) {
		db.execute("UPDATE booking.bookings SET status = 'COMPLETED', boarded_at = now(), boarding_method = 'PIN', "
				+ "boarding_offline = false, dropped_off_at = now(), cash_collection_status = 'COLLECTED', "
				+ "cash_recorded_at = now() WHERE id = ?", booking);
	}

	private Staff staff() {
		return new StaffTokens(db, tokens).staff("SAFETY_OFFICER");
	}

	private ResultActions keyed(String path, String json) throws Exception {
		return api.send(hana, post(path).header("Idempotency-Key", UUID.randomUUID().toString()), json)
			.andExpect(status().is2xxSuccessful());
	}

	private ResultActions staff(Staff staff,
			org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String json)
			throws Exception {
		return api.send(new Passenger(staff.id(), staff.bearer()), request, json);
	}

}
