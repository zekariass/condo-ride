package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.contact.infrastructure.ChatStore;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Passenger and driver write to and call each other, and who else may read it (contact module). */
@IntegrationTest
class ChatTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	ChatStore store;

	private BookingApi api;

	private OnTheWay way;

	private StoredMessages messages;

	private Passenger hana;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
		messages = new StoredMessages(db);
		hana = api.passenger();
	}

	/** They would show up in the tests of the desks. Only those of the trips here: others left links and SMS of their own. */
	@AfterEach
	void tearDown() {
		String mine = " IN (SELECT ride_id FROM contact.messages)";
		for (String table : new String[] { "incident_texts", "incident_entries" }) {
			db.execute("DELETE FROM safety." + table + " WHERE incident_id IN (SELECT id FROM safety.incidents WHERE ride_id"
					+ mine + ")");
		}
		db.execute("DELETE FROM safety.incidents WHERE ride_id" + mine);
		db.execute("DELETE FROM safety.support_entries WHERE case_id IN (SELECT id FROM safety.support_cases WHERE ride_id"
				+ mine + ")");
		db.execute("DELETE FROM safety.support_cases WHERE ride_id" + mine);
	}

	@Test
	void theTwoWriteToEachOther() throws Exception {
		Published ride = way.today(3);
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		Passenger driver = OnTheWay.driver(ride);
		messages.to(hana.id());

		contact(hana, booking).andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
			.andExpect(jsonPath("$.role").value("DRIVER"))
			.andExpect(jsonPath("$.firstName").isNotEmpty())
			.andExpect(jsonPath("$.canWrite").value(true))
			.andExpect(jsonPath("$.unread").value(0))
			.andExpect(jsonPath("$.last").doesNotExist());
		String at = read(write(driver, booking, "  I am at the gate  ").andExpect(status().isCreated())
			.andExpect(jsonPath("$.mine").value(true))
			.andExpect(jsonPath("$.text").value("I am at the gate"))
			.andExpect(jsonPath("$.read").value(false)), "$.at");

		contact(hana, booking).andExpect(jsonPath("$.unread").value(1))
			.andExpect(jsonPath("$.last.text").value("I am at the gate"))
			.andExpect(jsonPath("$.last.mine").value(false));
		assertThat(messages.to(hana.id())).contains("CHAT_FROM_DRIVER");
		assertThat(messages.target(hana.id(), "CHAT_FROM_DRIVER")).isEqualTo("CHAT " + booking);
		assertThat(messages.params(hana.id(), "CHAT_FROM_DRIVER")).doesNotContain("gate");

		assertThat(unreadMessages()).isEqualTo(1);
		reads(hana, booking, at);
		contact(hana, booking).andExpect(jsonPath("$.unread").value(0));
		assertThat(unreadMessages()).isZero();
		chat(driver, booking).andExpect(jsonPath("$.messages[0].read").value(true))
			.andExpect(jsonPath("$.contact.role").value("PASSENGER"))
			.andExpect(jsonPath("$.contact.firstName").value("Hana"))
			.andExpect(jsonPath("$.trip.toAm").isNotEmpty());
		// Reading an older message again takes nothing back, and nobody reads the future.
		reads(hana, booking, "2020-01-01T00:00:00Z");
		reads(hana, booking, "2099-01-01T00:00:00Z");
		write(driver, booking, "Blue car").andExpect(status().isCreated());
		contact(hana, booking).andExpect(jsonPath("$.unread").value(1));

		write(hana, booking, "Coming").andExpect(status().isCreated());
		assertThat(messages.to(ride.driverId())).contains("CHAT_FROM_PASSENGER");
		chat(hana, booking).andExpect(jsonPath("$.messages[*].mine", contains(false, false, true)))
			.andExpect(jsonPath("$.messages[*].read", contains(false, false, false)));
		refused(write(hana, booking, "   "), 400, "VALIDATION_FAILED");
		refused(write(hana, booking, "x".repeat(501)), 400, "VALIDATION_FAILED");
	}

	@Test
	void whoWritesInShortLinesIsAnnouncedOnce() throws Exception {
		Published ride = way.today(3);
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		for (String text : new String[] { "Hello", "it is", "raining" }) {
			write(hana, booking, text).andExpect(status().isCreated());
		}
		assertThat(announced(ride.driverId())).isEqualTo(1);
		db.execute("UPDATE contact.messages SET sent_at = sent_at - interval '3 minutes' WHERE booking_id = ?", booking);
		write(hana, booking, "Still there?").andExpect(status().isCreated());
		assertThat(announced(ride.driverId())).isEqualTo(2);
		// Read at once, so the next one is news again.
		reads(OnTheWay.driver(ride), booking, Instant.now().toString());
		write(hana, booking, "Thanks").andExpect(status().isCreated());
		assertThat(announced(ride.driverId())).isEqualTo(3);
	}

	@Test
	void theSameTapWritesOnce() throws Exception {
		UUID booking = api.booked(hana, way.today(3), 0, 4, 1);
		String key = UUID.randomUUID().toString();
		for (int i = 0; i < 2; i++) {
			api.send(hana, post(at(booking, "/messages")).header("Idempotency-Key", key), text("Hello"))
				.andExpect(status().isCreated());
		}
		chat(hana, booking).andExpect(jsonPath("$.messages.length()").value(1));
	}

	@Test
	void phoneNumbersAreThereAroundTheRideOnly() throws Exception {
		Published ride = way.today(3);
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		Passenger driver = OnTheWay.driver(ride);
		contact(hana, booking).andExpect(jsonPath("$.phone").doesNotExist())
			.andExpect(jsonPath("$.callFrom").isNotEmpty());
		assertThat(body(contact(driver, booking))).doesNotContain(phone(hana.id()));

		way.shouldHaveLeft(ride, Duration.ofMinutes(-29));
		contact(hana, booking).andExpect(jsonPath("$.phone").value(phone(ride.driverId())));
		contact(driver, booking).andExpect(jsonPath("$.phone").value(phone(hana.id())));
		passengers(driver, ride).andExpect(jsonPath("$[0].phone").value(phone(hana.id())));

		arrived(booking, Duration.ofMinutes(59));
		contact(hana, booking).andExpect(jsonPath("$.phone").value(phone(ride.driverId())))
			.andExpect(jsonPath("$.openUntil").isNotEmpty());
		write(hana, booking, "My bag!").andExpect(status().isCreated());
		arrived(booking, Duration.ofMinutes(61));
		contact(hana, booking).andExpect(jsonPath("$.phone").doesNotExist())
			.andExpect(jsonPath("$.canWrite").value(false));
		contact(driver, booking).andExpect(jsonPath("$.phone").doesNotExist());
		refused(write(hana, booking, "Hello?"), 409, "INVALID_STATE");
		chat(hana, booking).andExpect(jsonPath("$.messages.length()").value(1));
	}

	@Test
	void onlyWhoHasASeat() throws Exception {
		Published ride = way.today(4);
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		Passenger driver = OnTheWay.driver(ride);
		way.shouldHaveLeft(ride, Duration.ofMinutes(-20));

		// A driver who has not accepted yet is nobody's driver.
		db.execute("UPDATE booking.bookings SET status = 'PENDING_DRIVER_APPROVAL', confirmed_at = NULL, "
				+ "participation_type = 'EN_ROUTE', driver_response_expires_at = now() + interval '5 minutes' WHERE id = ?",
				booking);
		refused(contact(hana, booking), 404, "NOT_FOUND");
		refused(contact(driver, booking), 404, "NOT_FOUND");
		passengers(driver, ride).andExpect(jsonPath("$").isEmpty());
		db.execute("UPDATE booking.bookings SET status = 'CONFIRMED', confirmed_at = now(), participation_type = 'ADVANCE', "
				+ "driver_response_expires_at = NULL WHERE id = ?", booking);
		write(hana, booking, "Hello").andExpect(status().isCreated());
		passengers(driver, ride).andExpect(jsonPath("$[0].bookingId").value(booking.toString()))
			.andExpect(jsonPath("$[0].unread").value(1));

		api.cancel(hana, booking, api.token(hana, booking)).andExpect(status().isOk());
		contact(driver, booking).andExpect(jsonPath("$.phone").doesNotExist())
			.andExpect(jsonPath("$.canWrite").value(false));
		chat(driver, booking).andExpect(jsonPath("$.messages.length()").value(1));
		refused(write(driver, booking, "Why?"), 409, "INVALID_STATE");
		passengers(driver, ride).andExpect(jsonPath("$").isEmpty());
	}

	@Test
	void staffReadsAfterAReportOnly() throws Exception {
		Published ride = way.today(4);
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		Passenger dawit = api.passenger();
		UUID other = api.booked(dawit, ride, 0, 4, 1);
		write(OnTheWay.driver(ride), booking, "Something rude").andExpect(status().isCreated());
		write(dawit, other, "Of another passenger").andExpect(status().isCreated());
		Staff officer = new StaffTokens(db, tokens).staff("SAFETY_OFFICER");
		Staff agent = new StaffTokens(db, tokens).staff("SUPPORT_AGENT");

		String lost = reported(hana, "LOST_ITEM", "PASSENGER", "bookingId", booking);
		refused(staff(agent, "/admin/v1/support-cases/" + lost + "/chat"), 404, "NOT_FOUND");
		refused(staff(new StaffTokens(db, tokens).staff("OPERATIONS_MANAGER"), "/admin/v1/support-cases/" + lost + "/chat"),
				404, "NOT_FOUND");

		String report = reported(hana, "HARASSMENT", "PASSENGER", "bookingId", booking);
		refused(staff(agent, "/admin/v1/support-cases/" + report + "/chat"), 404, "NOT_FOUND");
		assertThat(audited(report)).isZero();
		staff(officer, "/admin/v1/support-cases/" + report + "/chat").andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].bookingId").value(booking.toString()))
			.andExpect(jsonPath("$[0].passengerName").value("Hana"))
			.andExpect(jsonPath("$[0].messages[0].by").value("DRIVER"))
			.andExpect(jsonPath("$[0].messages[0].text").value("Something rude"));
		assertThat(audited(report)).isEqualTo(1);

		String byDriver = reported(OnTheWay.driver(ride), "HARASSMENT", "DRIVER", "rideId", ride.id());
		staff(officer, "/admin/v1/support-cases/" + byDriver + "/chat").andExpect(jsonPath("$.length()").value(2));

		String call = read(api.send(hana, post("/v1/sos"), "{\"rideId\":\"%s\"}".formatted(ride.id()))
			.andExpect(status().isCreated()), "$.id");
		refused(staff(agent, "/admin/v1/incidents/" + call + "/chat"), 403, "FORBIDDEN");
		staff(officer, "/admin/v1/incidents/" + call + "/chat").andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].messages.length()").value(1));
		assertThat(audited(call)).isEqualTo(1);
	}

	@Test
	void conversationsGoAsAWhole() throws Exception {
		Published ride = way.today(4);
		UUID old = api.booked(hana, ride, 0, 4, 1);
		UUID recent = api.booked(api.passenger(), ride, 0, 4, 1);
		for (UUID booking : new UUID[] { old, recent }) {
			write(OnTheWay.driver(ride), booking, "First").andExpect(status().isCreated());
			db.execute("UPDATE contact.messages SET sent_at = now() - interval '91 days' WHERE booking_id = ?", booking);
		}
		write(OnTheWay.driver(ride), recent, "Second").andExpect(status().isCreated());
		store.purgeQuietSince(Instant.now().minus(Duration.ofDays(90)));
		assertThat(count(old)).isZero();
		assertThat(count(recent)).isEqualTo(2);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private ResultActions contact(Passenger person, UUID booking) throws Exception {
		return api.send(person, get(at(booking, "")), "");
	}

	private ResultActions chat(Passenger person, UUID booking) throws Exception {
		return api.send(person, get(at(booking, "/messages")), "");
	}

	private ResultActions passengers(Passenger driver, Published ride) throws Exception {
		return api.send(driver, get("/v1/driver/rides/" + ride.id() + "/contacts"), "").andExpect(status().isOk());
	}

	private ResultActions write(Passenger person, UUID booking, String text) throws Exception {
		return api.send(person, post(at(booking, "/messages")).header("Idempotency-Key", UUID.randomUUID().toString()),
				text(text));
	}

	private void reads(Passenger person, UUID booking, String until) throws Exception {
		api.send(person, put(at(booking, "/read")), "{\"until\":\"" + until + "\"}").andExpect(status().isNoContent());
	}

	private ResultActions staff(Staff staff, String path) throws Exception {
		return api.send(new Passenger(staff.id(), staff.bearer()), get(path), "");
	}

	private String reported(Passenger person, String topic, String role, String about, UUID id) throws Exception {
		return read(api.send(person, post("/v1/support-cases").header("Idempotency-Key", UUID.randomUUID().toString()),
				"{\"topic\":\"%s\",\"role\":\"%s\",\"%s\":\"%s\",\"message\":\"Hello\"}".formatted(topic, role, about, id))
			.andExpect(status().isCreated()), "$.supportCase.id");
	}

	private static String at(UUID booking, String more) {
		return "/v1/contacts/" + booking + more;
	}

	private static String text(String text) {
		return "{\"text\":\"" + text + "\"}";
	}

	private void arrived(UUID booking, Duration ago) {
		db.execute("UPDATE booking.bookings SET status = 'COMPLETED', boarded_at = now() - interval '2 hours', "
				+ "boarding_method = 'PIN', boarding_offline = false, dropped_off_at = now() - ?::interval, "
				+ "cash_collection_status = 'COLLECTED', cash_recorded_at = now() WHERE id = ?", ago.toMinutes() + " minutes",
				booking);
	}

	private String phone(UUID userId) {
		return db.fetchValue("SELECT phone_e164 FROM identity.users WHERE id = ?", userId).toString();
	}

	private long announced(UUID userId) throws Exception {
		return messages.to(userId).stream().filter("CHAT_FROM_PASSENGER"::equals).count();
	}

	private int unreadMessages() {
		return db.resultQuery("SELECT count(*)::int FROM notification.messages WHERE user_id = ? AND type = 'CHAT_FROM_DRIVER' "
				+ "AND read_at IS NULL", hana.id()).fetchOne(0, Integer.class);
	}

	private int audited(String target) {
		return db.resultQuery("SELECT count(*)::int FROM admin.audit_logs WHERE target_id = ? AND action LIKE '%CHAT_VIEWED'",
				target).fetchOne(0, Integer.class);
	}

	private int count(UUID booking) {
		return db.resultQuery("SELECT count(*)::int FROM contact.messages WHERE booking_id = ?", booking)
			.fetchOne(0, Integer.class);
	}

}
