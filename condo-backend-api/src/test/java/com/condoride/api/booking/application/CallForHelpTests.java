package com.condoride.api.booking.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.safety.application.HelpTexts;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SOS from the call to the closing: the person, their trusted contacts and the safety desk (safety module). */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class CallForHelpTests {

	/** {@code condoride.safety.desk-phones} of the tests. */
	private static final String DESK = "+251900000001";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	HelpTexts texts;

	private BookingApi api;

	private OnTheWay way;

	private Staff officer;

	@BeforeEach
	void setUp() {
		db.execute("DELETE FROM safety.incident_texts");
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
		officer = new StaffTokens(db, tokens).staff("SAFETY_OFFICER");
	}

	@Test
	void theContactsFollowUntilTheDeskClosesTheCall(CapturedOutput output) throws Exception {
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		db.execute("UPDATE identity.users SET preferred_language = 'en' WHERE id = ?", hana.id());
		String mother = trust(hana, "Mother");
		api.booked(hana, ride, 0, 2, 1);

		String called = body(call(hana, ride, "{\"lat\":9.0111,\"lng\":38.7222,\"accuracyM\":12.5}")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.contacts[0].name").value("Mother"))
			.andExpect(jsonPath("$.contacts[0].status").value("PENDING"))
			.andExpect(jsonPath("$.closed").value(false)));
		String id = JsonPath.read(called, "$.id");
		assertThat(output).contains("SOS: call for help " + id);
		texts.run();

		assertThat(inbox(DESK)).hasSize(1).first().asString().contains("Hana Bekele", "passenger");
		String sms = inbox(mother).getFirst();
		assertThat(sms).contains("Hana Bekele", "SOS", "991");
		String token = sms.replaceAll("(?s).*/t/([A-Za-z0-9_-]{43}).*", "$1");
		assertThat(output).doesNotContain(token).doesNotContain(mother);
		shared(token).andExpect(status().isOk())
			.andExpect(jsonPath("$.help.location.lat").value(9.0111))
			.andExpect(jsonPath("$.help.safeAt").doesNotExist())
			.andExpect(jsonPath("$.details.vehicle.plate").isNotEmpty());

		api.send(hana, put("/v1/sos/" + id + "/location"), "{\"lat\":9.02,\"lng\":38.73}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.contacts[0].status").value("SENT"));
		shared(token).andExpect(jsonPath("$.help.location.lat").value(9.02));

		// Links that the passenger made do not tell that they called for help.
		desk(post(at(id, "/take")), "").andExpect(status().isOk())
			.andExpect(jsonPath("$.incident.status").value("IN_PROGRESS"))
			.andExpect(jsonPath("$.incident.handledBy").value("Test Staff"));
		open(hana, ride).andExpect(jsonPath("$.sos.seenAt").isNotEmpty());

		api.send(hana, post("/v1/sos/" + id + "/safe"), "").andExpect(jsonPath("$.safeAt").isNotEmpty());
		api.send(hana, post("/v1/sos/" + id + "/safe"), "").andExpect(status().isOk());
		texts.run();
		assertThat(inbox(mother)).hasSize(2).first().asString().contains("safe");
		shared(token).andExpect(jsonPath("$.help.safeAt").isNotEmpty());

		desk(post(at(id, "/close")), "{\"outcome\":\"HELPED\",\"note\":\" Spoke to her \"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.incident.outcome").value("HELPED"))
			.andExpect(jsonPath("$.entries[*].type",
					org.hamcrest.Matchers.contains("RAISED", "TAKEN", "SAFE", "CLOSED")))
			.andExpect(jsonPath("$.entries[3].note").value("Spoke to her"));
		refused(shared(token), 404, "NOT_FOUND");
		open(hana, ride).andExpect(jsonPath("$.sos").doesNotExist());
		api.send(hana, put("/v1/sos/" + id + "/location"), "{\"lat\":1,\"lng\":1}")
			.andExpect(jsonPath("$.closed").value(true));
		assertThat(db.fetchValue("SELECT public.ST_Y(location::public.geometry)::numeric(5,2)::text "
				+ "FROM safety.incidents WHERE id = ?::uuid", id)).isEqualTo("9.02");
		refused(desk(post(at(id, "/close")), "{\"outcome\":\"OTHER\",\"note\":\"again\"}"), 409, "INVALID_STATE");
	}

	@Test
	void callingAgainIsTheSameCallUntilTheySaidTheyAreSafe() throws Exception {
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		String friend = trust(hana, "Friend");
		api.booked(hana, ride, 0, 2, 1);
		List<Callable<String>> calls = java.util.Collections.nCopies(6, () -> read(call(hana, ride, null), "$.id"));
		assertThat(BookingApi.together(calls)).hasSize(6).containsOnly((String) read(open(hana, ride), "$.sos.id"));
		texts.run();
		assertThat(inbox(friend)).hasSize(1);

		String id = read(open(hana, ride), "$.sos.id");
		desk(post(at(id, "/take")), "").andExpect(status().isOk());
		api.send(hana, post("/v1/sos/" + id + "/safe"), "").andExpect(status().isOk());
		texts.run();
		// It starts again: everybody hears it, and somebody has to look at it once more.
		call(hana, ride, null).andExpect(jsonPath("$.id").value(id)).andExpect(jsonPath("$.safeAt").doesNotExist());
		texts.run();
		assertThat(inbox(friend)).hasSize(3);
		desk(get(at(id, "")), "").andExpect(jsonPath("$.incident.status").value("OPEN"))
			.andExpect(jsonPath("$.entries[3].type").value("CALLED_AGAIN"));
	}

	@Test
	void theDriverAndPassengersMayCallAndNobodyElse() throws Exception {
		Published ride = way.today(2);
		Passenger driver = OnTheWay.driver(ride);
		String wife = trust(driver, "Wife");
		String id = read(call(driver, ride, null).andExpect(status().isCreated()), "$.id");
		texts.run();
		shared(inbox(wife).getFirst().replaceAll("(?s).*/t/([A-Za-z0-9_-]{43}).*", "$1")).andExpect(status().isOk())
			.andExpect(jsonPath("$.driverSharing").value(true))
			.andExpect(jsonPath("$.help.location").doesNotExist())
			.andExpect(jsonPath("$.details.to.nameEn").isNotEmpty());
		desk(get(at(id, "")), "").andExpect(jsonPath("$.incident.reporterRole").value("DRIVER"))
			.andExpect(jsonPath("$.trip").doesNotExist());

		Passenger stranger = api.passenger();
		refused(call(stranger, ride, null), 404, "NOT_FOUND");
		refused(api.send(stranger, post("/v1/sos/" + id + "/safe"), ""), 404, "NOT_FOUND");
		refused(api.send(stranger, put("/v1/sos/" + id + "/location"), "{\"lat\":9,\"lng\":38}"), 404, "NOT_FOUND");

		// Also somebody whose trip is over, and without any trusted contact.
		Passenger past = api.passenger();
		UUID booking = api.booked(past, ride, 0, 1, 1);
		api.cancel(past, booking, api.token(past, booking)).andExpect(status().isOk());
		call(past, ride, null).andExpect(status().isCreated()).andExpect(jsonPath("$.contacts").isEmpty());
	}

	@Test
	void theDeskSeesWhatItNeedsAndEveryLookAtPhoneNumbersIsRecorded() throws Exception {
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		String mother = trust(hana, "Mother");
		UUID booking = api.booked(hana, ride, 0, 2, 1);
		int before = read(desk(get("/admin/v1/incidents/summary"), ""), "$.open");
		String id = read(call(hana, ride, "{\"lat\":9.01,\"lng\":38.72}"), "$.id");

		desk(get("/admin/v1/incidents/summary"), "").andExpect(jsonPath("$.open").value(before + 1))
			.andExpect(jsonPath("$.oldestOpenAt").isNotEmpty());
		desk(get("/admin/v1/incidents"), "").andExpect(jsonPath("$.items[0].id").value(id))
			.andExpect(jsonPath("$.items[0].kind").value("SOS"))
			.andExpect(jsonPath("$.items[0].ride.vehicle.plate").isNotEmpty());
		String detail = body(desk(get(at(id, "")), "").andExpect(jsonPath("$.phoneLocation.point.lng").value(38.72))
			.andExpect(jsonPath("$.trip.bookingId").value(booking.toString()))
			.andExpect(jsonPath("$.trip.toEn").isNotEmpty()));
		assertThat(detail).doesNotContain(mother).doesNotContain(phone(hana.id()));

		desk(get(at(id, "/contacts")), "").andExpect(jsonPath("$.reporter.phone").value(phone(hana.id())))
			.andExpect(jsonPath("$.driver.phone").value(phone(ride.driverId())))
			.andExpect(jsonPath("$.trustedContacts[0].phone").value(mother));
		refused(desk(post(at(id, "/close")), "{\"outcome\":\"HELPED\",\"note\":\"x\"}"), 409, "INVALID_STATE");
		desk(post(at(id, "/notes")), "{\"note\":\"Called back\"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.entries[1].note").value("Called back"))
			.andExpect(jsonPath("$.entries[1].byStaff").value(true));
		desk(post(at(id, "/take")), "").andExpect(status().isOk());
		desk(post(at(id, "/take")), "").andExpect(status().isOk());
		desk(post(at(id, "/close")), "{\"outcome\":\"FALSE_ALARM\",\"note\":\"Pressed by mistake\"}")
			.andExpect(status().isOk());
		assertThat(db.resultQuery("SELECT action FROM admin.audit_logs WHERE target_id = ? ORDER BY at, id", id)
			.fetch(0, String.class)).containsExactly("INCIDENT_CONTACTS_VIEWED", "INCIDENT_NOTE_ADDED",
					"INCIDENT_TAKEN", "INCIDENT_CLOSED");
		desk(get("/admin/v1/incidents").param("closed", "true").param("limit", "1"), "")
			.andExpect(jsonPath("$.items[0].id").value(id));

		String agent = new StaffTokens(db, tokens).staffToken("SUPPORT_AGENT");
		refused(mvc.perform(get(at(id, "/contacts")).header(HttpHeaders.AUTHORIZATION, agent)), 403, "FORBIDDEN");
		refused(desk(get(at(UUID.randomUUID().toString(), "")), ""), 404, "NOT_FOUND");
	}

	@Test
	void aLinkThePassengerMadeDoesNotTellAboutTheCall() throws Exception {
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		UUID booking = api.booked(hana, ride, 0, 2, 1);
		String url = read(api.send(hana, post("/v1/bookings/" + booking + "/share-links"), ""), "$.url");
		call(hana, ride, "{\"lat\":9.01,\"lng\":38.72}").andExpect(status().isCreated());
		shared(url.substring(url.lastIndexOf('/') + 1)).andExpect(jsonPath("$.state").value("WAITING"))
			.andExpect(jsonPath("$.help").doesNotExist());
	}

	// ------------------------------------------------------------------------------------------------ helpers

	/** @return the number of the new contact */
	private String trust(Passenger user, String name) throws Exception {
		String phone = "+2517" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999);
		api.send(user, post("/v1/me/trusted-contacts"),
				"{\"name\":\"%s\",\"phone\":\"0%s\"}".formatted(name, phone.substring(4)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.phone").value(phone));
		return phone;
	}

	private ResultActions call(Passenger user, Published ride, String location) throws Exception {
		return api.send(user, post("/v1/sos"), "{\"rideId\":\"%s\"%s}".formatted(ride.id(),
				location == null ? "" : ",\"location\":" + location));
	}

	private ResultActions open(Passenger user, Published ride) throws Exception {
		return api.send(user, get("/v1/sos").param("rideId", ride.id().toString()), "");
	}

	private ResultActions shared(String token) throws Exception {
		return mvc.perform(get("/public/v1/trip-shares/" + token));
	}

	private static String at(String id, String path) {
		return "/admin/v1/incidents/" + id + path;
	}

	private ResultActions desk(
			org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String json)
			throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, officer.bearer());
		if (!json.isEmpty()) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	/** Newest first. The inbox keeps the messages of other tests, so only recent ones count for the desk. */
	private List<String> inbox(String phone) throws Exception {
		String messages = body(mvc.perform(get("/dev/v1/sms-inbox").param("phone", phone)));
		List<String> all = JsonPath.read(messages, "$[*].text");
		return phone.equals(DESK) ? all.subList(0, Math.min(1, all.size())) : all;
	}

	private String phone(UUID userId) {
		return db.resultQuery("SELECT phone_e164 FROM identity.users WHERE id = ?", userId).fetchOne(0, String.class);
	}

}
