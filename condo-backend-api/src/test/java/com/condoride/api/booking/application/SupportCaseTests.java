package com.condoride.api.booking.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Asking for help and reporting something, from the first message to the closing (safety module). */
@IntegrationTest
class SupportCaseTests {

	private static final String CASES = "/admin/v1/support-cases";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private BookingApi api;

	private OnTheWay way;

	private StoredMessages messages;

	private Staff agent;

	private Staff officer;

	@BeforeEach
	void setUp() {
		// Only the cases of the running test wait.
		db.execute("DELETE FROM safety.support_entries");
		db.execute("DELETE FROM safety.support_cases");
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
		messages = new StoredMessages(db);
		agent = new StaffTokens(db, tokens).staff("SUPPORT_AGENT");
		officer = new StaffTokens(db, tokens).staff("SAFETY_OFFICER");
	}

	@Test
	void aConversationFromTheQuestionToTheClosing() throws Exception {
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		UUID booking = api.booked(hana, ride, 0, 2, 1);
		messages.to(hana.id());

		ResultActions opened = ask(hana, "LOST_ITEM", "PASSENGER", booking, null, "  I left my umbrella  ");
		opened.andExpect(status().isCreated())
			.andExpect(jsonPath("$.supportCase.status").value("OPEN"))
			.andExpect(jsonPath("$.supportCase.trip.bookingId").value(booking.toString()))
			.andExpect(jsonPath("$.supportCase.trip.rideId").value(ride.id().toString()))
			.andExpect(jsonPath("$.supportCase.trip.toAm").isNotEmpty())
			.andExpect(jsonPath("$.messages[0].mine").value(true))
			.andExpect(jsonPath("$.messages[0].text").value("I left my umbrella"));
		String id = read(opened, "$.supportCase.id");
		String code = read(opened, "$.supportCase.code");
		assertThat(code).matches("SC-[2-9A-Z]{5}");

		staff(agent, get(at(id, "")), "").andExpect(jsonPath("$.supportCase.desk").value("SUPPORT"))
			.andExpect(jsonPath("$.supportCase.reporterName").value("Hana Bekele"))
			.andExpect(jsonPath("$.ride.vehicle.plate").isNotEmpty())
			.andExpect(jsonPath("$.trip.bookingId").value(booking.toString()))
			.andExpect(jsonPath("$.mine").value(false));
		staff(agent, post(at(id, "/notes")), text("Driver has it")).andExpect(status().isOk());
		staff(agent, post(at(id, "/messages")), text("The driver has your umbrella.")).andExpect(status().isOk())
			.andExpect(jsonPath("$.supportCase.status").value("ANSWERED"))
			.andExpect(jsonPath("$.supportCase.waitingSince").doesNotExist())
			.andExpect(jsonPath("$.supportCase.assignedTo").value("Test Staff"))
			.andExpect(jsonPath("$.mine").value(true));
		assertThat(messages.to(hana.id())).contains("SUPPORT_ANSWERED");
		assertThat(messages.target(hana.id(), "SUPPORT_ANSWERED")).isEqualTo("SUPPORT_CASE " + id);
		assertThat(messages.params(hana.id(), "SUPPORT_ANSWERED")).contains(code).doesNotContain("umbrella");

		// Nothing that staff says among themselves, and no names.
		String seen = body(mine(hana, id).andExpect(jsonPath("$.messages.length()").value(2))
			.andExpect(jsonPath("$.messages[1].mine").value(false)));
		assertThat(seen).doesNotContain("Driver has it").doesNotContain("Test Staff");

		write(hana, id, "Thank you! When?").andExpect(status().isCreated())
			.andExpect(jsonPath("$.supportCase.status").value("OPEN"));
		staff(agent, post(at(id, "/close")), "{\"outcome\":\"SOLVED\",\"note\":\"Handed over\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.supportCase.outcome").value("SOLVED"))
			.andExpect(jsonPath("$.entries[*].type", contains("MESSAGE", "NOTE", "MESSAGE", "MESSAGE", "CLOSED")));
		assertThat(messages.to(hana.id())).contains("SUPPORT_CLOSED");
		mine(hana, id).andExpect(jsonPath("$.supportCase.status").value("CLOSED"))
			.andExpect(jsonPath("$.supportCase.canReply").value(true))
			.andExpect(jsonPath("$.messages.length()").value(3));
		refused(staff(agent, post(at(id, "/messages")), text("One more")), 409, "INVALID_STATE");
		staff(agent, post(at(id, "/notes")), text("Called to check")).andExpect(status().isOk());

		assertThat(db.resultQuery("SELECT action FROM admin.audit_logs WHERE target_id = ? ORDER BY at, id", id)
			.fetch(0, String.class)).containsExactly("SUPPORT_CASE_NOTE_ADDED", "SUPPORT_CASE_ANSWERED",
					"SUPPORT_CASE_CLOSED", "SUPPORT_CASE_NOTE_ADDED");
	}

	@Test
	void aClosedCaseGoesOnForAWhile() throws Exception {
		Passenger hana = api.passenger();
		String id = open(hana, "ACCOUNT");
		staff(agent, post(at(id, "/close")), "{\"outcome\":\"NOT_SOLVED\",\"note\":\"x\"}").andExpect(status().isOk());
		write(hana, id, "Still wrong").andExpect(status().isCreated())
			.andExpect(jsonPath("$.supportCase.status").value("OPEN"));
		staff(agent, get(at(id, "")), "").andExpect(jsonPath("$.supportCase.outcome").doesNotExist())
			.andExpect(jsonPath("$.supportCase.waitingSince").isNotEmpty());

		staff(agent, post(at(id, "/close")), "{\"outcome\":\"SOLVED\",\"note\":\"x\"}").andExpect(status().isOk());
		db.execute("UPDATE safety.support_cases SET closed_at = now() - interval '15 days' WHERE id = ?::uuid", id);
		mine(hana, id).andExpect(jsonPath("$.supportCase.canReply").value(false));
		refused(write(hana, id, "And again"), 409, "INVALID_STATE");
	}

	@Test
	void reportsAboutSafetyAreForTheSafetyDeskOnly() throws Exception {
		Passenger hana = api.passenger();
		String report = open(hana, "HARASSMENT");
		String question = open(hana, "OTHER");

		staff(agent, get(CASES), "").andExpect(jsonPath("$.items[*].id", contains(question)));
		staff(officer, get(CASES), "").andExpect(jsonPath("$.items[*].id", contains(report)));
		staff(agent, get(CASES).param("desk", "SAFETY"), "").andExpect(jsonPath("$.items").isEmpty());
		for (MockHttpServletRequestBuilder request : List.of(get(at(report, "")), get(at(report, "/contacts")),
				post(at(report, "/take")))) {
			refused(staff(agent, request, ""), 404, "NOT_FOUND");
		}
		refused(staff(agent, post(at(report, "/messages")), text("Hello")), 404, "NOT_FOUND");
		staff(agent, get(CASES + "/summary"), "").andExpect(jsonPath("$.waiting").value(1))
			.andExpect(jsonPath("$.waitingForSafety").value(0));
		Staff manager = new StaffTokens(db, tokens).staff("OPERATIONS_MANAGER");
		staff(manager, get(CASES + "/summary"), "").andExpect(jsonPath("$.waiting").value(2))
			.andExpect(jsonPath("$.waitingForSafety").value(1))
			.andExpect(jsonPath("$.oldestWaitingSince").isNotEmpty());
		refused(staff(new StaffTokens(db, tokens).staff("FINANCE_OFFICER"), get(CASES), ""), 403, "FORBIDDEN");

		// What turns out to be about safety leaves the support desk, and somebody there has to take it.
		staff(agent, post(at(question, "/take")), "").andExpect(jsonPath("$.mine").value(true));
		staff(agent, put(at(question, "/topic")), "{\"topic\":\"UNSAFE_DRIVING\"}").andExpect(status().isNoContent());
		refused(staff(agent, get(at(question, "")), ""), 404, "NOT_FOUND");
		staff(officer, get(at(question, "")), "").andExpect(jsonPath("$.supportCase.assignedTo").doesNotExist())
			.andExpect(jsonPath("$.entries[2].type").value("MOVED"))
			.andExpect(jsonPath("$.entries[2].text").value("UNSAFE_DRIVING"));
	}

	@Test
	void whoWaitsLongestComesFirstAlsoWhenTheyWriteAgain() throws Exception {
		Passenger hana = api.passenger();
		Passenger sara = api.passenger();
		String first = open(hana, "OTHER");
		String second = open(sara, "PAYMENT");
		String third = open(sara, "TRIP");
		write(hana, first, "Hello?").andExpect(status().isCreated());
		staff(agent, get(CASES), "").andExpect(jsonPath("$.items[*].id", contains(first, second, third)));

		ResultActions page = staff(agent, get(CASES).param("limit", "2"), "");
		page.andExpect(jsonPath("$.items[*].id", contains(first, second)));
		staff(agent, get(CASES).param("limit", "2").param("cursor", (String) read(page, "$.nextCursor")), "")
			.andExpect(jsonPath("$.items[*].id", contains(third)))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());

		staff(agent, post(at(first, "/messages")), text("Yes?")).andExpect(status().isOk());
		staff(agent, post(at(second, "/messages")), text("Yes?")).andExpect(status().isOk());
		page = staff(agent, get(CASES).param("status", "ANSWERED").param("limit", "1"), "");
		page.andExpect(jsonPath("$.items[*].id", contains(second)));
		staff(agent, get(CASES).param("status", "ANSWERED").param("cursor", (String) read(page, "$.nextCursor")), "")
			.andExpect(jsonPath("$.items[*].id", contains(first)));
		staff(agent, get(CASES).param("status", "ANSWERED").param("mine", "true"), "")
			.andExpect(jsonPath("$.items.length()").value(2));
		staff(officer, get(CASES).param("status", "ANSWERED").param("mine", "true"), "")
			.andExpect(jsonPath("$.items").isEmpty());
		refused(staff(agent, get(CASES).param("cursor", "x"), ""), 400, "VALIDATION_FAILED");
	}

	@Test
	void staffFindsACaseByItsCodeOrThePhoneNumber() throws Exception {
		Passenger hana = api.passenger();
		ResultActions opened = ask(hana, "OTHER", "PASSENGER", null, null, "Hello");
		String id = read(opened, "$.supportCase.id");
		String code = read(opened, "$.supportCase.code");
		String report = open(hana, "ACCIDENT");
		String phone = phone(hana.id());
		for (String q : List.of(code, code.toLowerCase().substring(3), "0" + phone.substring(4))) {
			staff(agent, get(CASES).param("q", q), "").andExpect(jsonPath("$.items[*].id", hasItem(id)))
				.andExpect(jsonPath("$.items[*].id", not(hasItem(report))));
		}
		staff(agent, get(CASES).param("q", "nothing"), "").andExpect(jsonPath("$.items").isEmpty());
	}

	@Test
	void driversAskAboutTheirRidesAndNobodyAboutOthers() throws Exception {
		Published ride = way.today(2);
		Passenger driver = OnTheWay.driver(ride);
		Passenger hana = api.passenger();
		UUID booking = api.booked(hana, ride, 0, 2, 1);
		Passenger stranger = api.passenger();

		ResultActions opened = ask(driver, "LOST_ITEM", "DRIVER", null, ride.id(), "Somebody left a bag");
		opened.andExpect(status().isCreated())
			.andExpect(jsonPath("$.supportCase.trip.bookingId").doesNotExist())
			.andExpect(jsonPath("$.supportCase.trip.fromEn").isNotEmpty());
		String id = read(opened, "$.supportCase.id");
		staff(agent, get(at(id, "/contacts")), "").andExpect(jsonPath("$.reporter.phone").value(phone(ride.driverId())))
			.andExpect(jsonPath("$.driver").doesNotExist());

		String about = read(ask(hana, "TRIP", "PASSENGER", booking, null, "Late"), "$.supportCase.id");
		assertThat(body(staff(agent, get(at(about, "")), ""))).doesNotContain(phone(hana.id()));
		staff(agent, get(at(about, "/contacts")), "").andExpect(jsonPath("$.reporter.phone").value(phone(hana.id())))
			.andExpect(jsonPath("$.driver.phone").value(phone(ride.driverId())));
		assertThat(db.fetch("SELECT 1 FROM admin.audit_logs WHERE target_id = ? "
				+ "AND action = 'SUPPORT_CASE_CONTACTS_VIEWED'", about)).hasSize(1);

		refused(ask(stranger, "TRIP", "PASSENGER", booking, null, "x"), 404, "NOT_FOUND");
		refused(ask(stranger, "TRIP", "DRIVER", null, ride.id(), "x"), 404, "NOT_FOUND");
		refused(ask(hana, "TRIP", "PASSENGER", null, ride.id(), "x"), 400, "VALIDATION_FAILED");
		refused(ask(driver, "TRIP", "DRIVER", booking, null, "x"), 400, "VALIDATION_FAILED");
		refused(ask(hana, "TRIP", "PASSENGER", null, null, "   "), 400, "VALIDATION_FAILED");
		refused(mine(stranger, id), 404, "NOT_FOUND");
		refused(write(stranger, id, "x"), 404, "NOT_FOUND");
		api.send(stranger, get("/v1/support-cases"), "").andExpect(jsonPath("$").isEmpty());
		api.send(driver, get("/v1/support-cases"), "").andExpect(jsonPath("$[0].id").value(id));
	}

	@Test
	void atMostFiveOpenCasesAlsoWhenAskedTogether() throws Exception {
		Passenger hana = api.passenger();
		List<Callable<Integer>> asking = java.util.Collections.nCopies(8,
				() -> ask(hana, "OTHER", "PASSENGER", null, null, "Hello").andReturn().getResponse().getStatus());
		assertThat(BookingApi.together(asking)).containsOnly(201, 409);
		api.send(hana, get("/v1/support-cases"), "").andExpect(jsonPath("$.length()").value(5));
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private String open(Passenger user, String topic) throws Exception {
		return read(ask(user, topic, "PASSENGER", null, null, "Hello").andExpect(status().isCreated()),
				"$.supportCase.id");
	}

	private ResultActions ask(Passenger user, String topic, String role, UUID bookingId, UUID rideId, String message)
			throws Exception {
		return api.send(user, post("/v1/support-cases").header("Idempotency-Key", UUID.randomUUID().toString()),
				"{\"topic\":\"%s\",\"role\":\"%s\",\"bookingId\":%s,\"rideId\":%s,\"message\":\"%s\"}".formatted(topic, role,
						quoted(bookingId), quoted(rideId), message));
	}

	private static String quoted(UUID id) {
		return id == null ? "null" : "\"" + id + "\"";
	}

	private ResultActions write(Passenger user, String id, String text) throws Exception {
		return api.send(user, post("/v1/support-cases/" + id + "/messages").header("Idempotency-Key",
				UUID.randomUUID().toString()), text(text));
	}

	private ResultActions mine(Passenger user, String id) throws Exception {
		return api.send(user, get("/v1/support-cases/" + id), "");
	}

	private static String text(String text) {
		return "{\"text\":\"" + text + "\"}";
	}

	private static String at(String id, String path) {
		return CASES + "/" + id + path;
	}

	private ResultActions staff(Staff staff, MockHttpServletRequestBuilder request, String json) throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, staff.bearer());
		if (!json.isEmpty()) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	private String phone(UUID userId) {
		return db.resultQuery("SELECT phone_e164 FROM identity.users WHERE id = ?", userId).fetchOne(0, String.class);
	}

}
