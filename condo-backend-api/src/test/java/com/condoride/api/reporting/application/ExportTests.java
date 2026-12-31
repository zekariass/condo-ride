package com.condoride.api.reporting.application;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.ride.application.RideFixtures.addis;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Files for authorities: what is in them, who may make them, and the record that stays (REG-01, REG-02, REG-13). */
@IntegrationTest
class ExportTests {

	private static final String PATH = "/admin/v1/reports/exports";

	/** Every test has a day of its own. */
	private static LocalDate free = LocalDate.of(2020, 3, 2);

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private ReportFixtures fixtures;

	private StaffTokens staff;

	private Staff operations;

	private LocalDate day;

	@BeforeEach
	void setUp() {
		fixtures = new ReportFixtures(mvc, db, tokens);
		staff = new StaffTokens(db, tokens);
		operations = staff.staff("OPERATIONS_MANAGER");
		day = free;
		free = free.plusDays(3);
	}

	private Published completed() throws Exception {
		Published ride = fixtures.trip(4);
		UUID booking = fixtures.booked(ride, 0, 4, 2);
		fixtures.moved(ride, addis(day, "07:30"));
		fixtures.carried(booking);
		fixtures.completed(ride, addis(day, "07:31"), addis(day, "08:20"));
		return ride;
	}

	private ResultActions make(String bearer, String kind, LocalDate from, LocalDate to) throws Exception {
		return mvc.perform(post(PATH).header(HttpHeaders.AUTHORIZATION, bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"kind":"%s","from":"%s","to":"%s","recipient":" Transport Bureau ","reason":"Letter 12/2026"}"""
				.formatted(kind, from, to)));
	}

	/** Without the mark at the start. */
	private List<String> lines(String bearer, String kind) throws Exception {
		String file = make(bearer, kind, day, day).andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(file).startsWith("\uFEFF").endsWith("\r\n");
		return List.of(file.substring(1).split("\r\n"));
	}

	private String plate(Published ride) {
		return "3 AA " + ride.vehicleId().toString().substring(0, 8).toUpperCase();
	}

	@Test
	void tripsAreThereWithoutTheirPassengers() throws Exception {
		Published ride = completed();
		Published calledOff = fixtures.another(ride, 3);
		fixtures.moved(calledOff, addis(day, "17:30"));
		fixtures.calledOff(calledOff, addis(day, "12:00"));
		db.execute("UPDATE driver.driver_profiles SET first_name = '=HYPERLINK(\"x\")', last_name = 'A, B' WHERE user_id = ?",
				ride.driverId());
		List<String> lines = lines(operations.bearer(), "TRIPS");
		assertThat(lines).hasSize(3);
		assertThat(lines.getFirst()).startsWith("trip_id,route_code,route_name,direction,driver_name,vehicle_plate");
		assertThat(lines.get(1)).startsWith(ride.id() + ",RT-")
			.contains(",OUTBOUND,\"'=HYPERLINK(\"\"x\"\") A, B\"," + plate(ride) + ",CAR,")
			.contains(day + "T07:30:00+03:00," + day + "T08:10:00+03:00," + day + "T07:31:00+03:00," + day
					+ "T08:20:00+03:00,COMPLETED,4,2,");
		assertThat(lines.get(2)).startsWith(calledOff.id().toString()).endsWith(",CANCELLED,3,0,0.00");
		assertThat(String.join("\n", lines)).doesNotContain("Hana").doesNotContain("+251");
	}

	@Test
	void vehiclesAndDriversAreThoseWhoDrove() throws Exception {
		Published ride = completed();
		Published calledOff = fixtures.trip(4);
		fixtures.moved(calledOff, addis(day, "09:00"));
		fixtures.calledOff(calledOff, addis(day, "08:00"));
		assertThat(lines(operations.bearer(), "VEHICLES")).hasSize(2)
			.last()
			.isEqualTo(plate(ride) + ",CAR,Toyota,Corolla,White,2018,4,APPROVED,1");
		assertThat(lines(operations.bearer(), "DRIVERS")).hasSize(2)
			.last()
			.asString()
			.startsWith(ride.driverId() + ",Abel Tesfaye,LICENSED_RIDE_HAILING_CAR,3,APPROVED,")
			.endsWith("," + plate(ride) + ",1");
	}

	@Test
	void positionsAreShortAndInOrder() throws Exception {
		Published ride = completed();
		String partition = "ride.ride_location_points_test_" + day.toString().replace('-', '_');
		db.execute("CREATE TABLE " + partition + " PARTITION OF ride.ride_location_points FOR VALUES FROM ('" + day
				+ "') TO ('" + day.plusDays(1) + "')");
		for (int minute : new int[] { 5, 1 }) {
			db.execute("INSERT INTO ride.ride_location_points (ride_id, driver_id, recorded_at, location, speed_mps, accuracy_m) "
					+ "VALUES (?, ?, ?::timestamptz, ST_MakePoint(38.75, 9.01)::geography, 10, NULL)", ride.id(),
					ride.driverId(), addis(day, "07:3" + minute).toString());
		}
		assertThat(lines(operations.bearer(), "POSITIONS")).containsExactly(
				"trip_id,vehicle_plate,recorded_at,latitude,longitude,speed_kmh,accuracy_m",
				ride.id() + "," + plate(ride) + "," + day + "T07:31:00+03:00,9.01,38.75,36,",
				ride.id() + "," + plate(ride) + "," + day + "T07:35:00+03:00,9.01,38.75,36,");
		db.execute("DROP TABLE " + partition);
		make(operations.bearer(), "POSITIONS", day, day.plusDays(6)).andExpect(status().isOk());
		make(operations.bearer(), "POSITIONS", day, day.plusDays(7)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("from"));
	}

	@Test
	void earningsAreForFinance() throws Exception {
		Published ride = completed();
		fixtures.settled(ride, addis(day, "08:20"), 2, 20_050, 2_000, 500);
		String finance = staff.staffToken("FINANCE_OFFICER");
		assertThat(lines(finance, "DRIVER_EARNINGS")).containsExactly(
				"driver_id,driver_name,trips,passengers,fares_in_cash_etb,fares_paid_online_etb,block_pickups_etb,"
						+ "commission_etb,net_earnings_etb",
				ride.driverId() + ",Abel Tesfaye,1,2,200.50,0.00,0.00,15.00,185.50");
		make(finance, "TRIPS", day, day).andExpect(status().isForbidden());
		make(operations.bearer(), "DRIVER_EARNINGS", day, day).andExpect(status().isForbidden());
		make(staff.staffToken("PLATFORM_ADMIN"), "DRIVER_EARNINGS", day, day).andExpect(status().isForbidden());
		make(staff.staffToken("ANALYST", "SUPPORT_AGENT"), "TRIPS", day, day).andExpect(status().isForbidden());
		assertThat(kinds(finance)).containsOnly("DRIVER_EARNINGS");
		assertThat(kinds(operations.bearer())).doesNotContain("DRIVER_EARNINGS");
	}

	private List<String> kinds(String bearer) throws Exception {
		return JsonPath.read(mvc.perform(get(PATH + "?limit=100").header(HttpHeaders.AUTHORIZATION, bearer))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8), "$.items[*].kind");
	}

	@Test
	void everyFileIsRecordedAndNoneIsKept() throws Exception {
		completed();
		long before = temporary();
		byte[] file = make(operations.bearer(), "TRIPS", day, day).andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
					"attachment; filename=\"condo-ride-trips-%s-%s.csv\"".formatted(day, day)))
			.andReturn()
			.getResponse()
			.getContentAsByteArray();
		String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
		mvc.perform(get(PATH + "?limit=1").header(HttpHeaders.AUTHORIZATION, operations.bearer()))
			.andExpect(jsonPath("$.items[0].kind").value("TRIPS"))
			.andExpect(jsonPath("$.items[0].recipient").value("Transport Bureau"))
			.andExpect(jsonPath("$.items[0].reason").value("Letter 12/2026"))
			.andExpect(jsonPath("$.items[0].lines").value(1))
			.andExpect(jsonPath("$.items[0].sha256").value(sha256))
			.andExpect(jsonPath("$.items[0].madeBy").value("Test Staff"));
		assertThat(db.resultQuery("SELECT reason || ' ' || (after ->> 'sha256') FROM admin.audit_logs WHERE actor_id = ? "
				+ "AND action = 'EXPORT_MADE'", operations.id()).fetch(0, String.class))
			.containsExactly("Letter 12/2026 " + sha256);
		assertThat(temporary()).isEqualTo(before);
	}

	private static long temporary() throws Exception {
		try (var files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
			return files.filter(path -> path.getFileName().toString().matches("export-.*\\.csv")).count();
		}
	}

	@Test
	void theListGoesOnWhereItEnded() throws Exception {
		for (int i = 0; i < 3; i++) {
			make(operations.bearer(), "VEHICLES", day, day).andExpect(status().isOk());
		}
		String first = mvc.perform(get(PATH + "?limit=2").header(HttpHeaders.AUTHORIZATION, operations.bearer()))
			.andReturn()
			.getResponse()
			.getContentAsString();
		String next = mvc
			.perform(get(PATH + "?limit=1").param("cursor", JsonPath.<String>read(first, "$.nextCursor"))
				.header(HttpHeaders.AUTHORIZATION, operations.bearer()))
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(JsonPath.<List<String>>read(first, "$.items[*].id"))
			.doesNotContain(JsonPath.<String>read(next, "$.items[0].id"));
		assertThat(Instant.parse(JsonPath.<String>read(next, "$.items[0].madeAt")))
			.isBefore(Instant.parse(JsonPath.<String>read(first, "$.items[1].madeAt")));
		mvc.perform(get(PATH + "?cursor=nonsense").header(HttpHeaders.AUTHORIZATION, operations.bearer()))
			.andExpect(status().isBadRequest());
	}

	@Test
	void nobodyMakesAFileWithoutSayingForWhomAndWhy() throws Exception {
		mvc.perform(post(PATH).header(HttpHeaders.AUTHORIZATION, operations.bearer())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"kind\":\"TRIPS\",\"from\":\"%s\",\"to\":\"%s\",\"recipient\":\" \",\"reason\":\"\"}".formatted(day,
					day)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors.length()").value(2));
	}

}
