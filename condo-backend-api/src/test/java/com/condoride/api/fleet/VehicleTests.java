package com.condoride.api.fleet;

import java.time.Year;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.web.problem.ApiException;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Vehicle registration, ownership, staff decisions and shared vehicles. */
@IntegrationTest
class VehicleTests {

	private static final String MINE = "/v1/driver/vehicles";

	private static final String ADMIN = "/admin/v1/vehicles";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	Vehicles vehicles;

	@Autowired
	TransactionTemplate tx;

	Driver driver;

	StaffTokens.Staff officer;

	@BeforeEach
	void setUp() {
		driver = driver();
		officer = new StaffTokens(db, tokens).staff("VERIFICATION_OFFICER");
	}

	@Test
	void aRegisteredVehicleIsPendingNormalisedAndListedForItsDriverOnly() throws Exception {
		String digits = digits();
		String body = body(driver.send(post(MINE), json("3", "አአ", " a " + digits.substring(0, 2) + "-" + digits.substring(2), "OWNER"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.plateRegion").value("AA"))
			.andExpect(jsonPath("$.plateNumber").value("A" + digits))
			.andExpect(jsonPath("$.relation").value("OWNER"))
			.andExpect(jsonPath("$.approvedPassengerSeats").doesNotExist())
			.andExpect(jsonPath("$.drivers").doesNotExist()));
		String id = JsonPath.read(body, "$.id");
		driver.send(get(MINE)).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(id));
		driver().send(get(MINE)).andExpect(jsonPath("$.length()").value(0));
		mvc.perform(get(MINE)).andExpect(status().isUnauthorized());
		assertThat(auditActions(id)).containsExactly("VEHICLE_REGISTERED");
	}

	@Test
	void wrongDetailsAreFieldErrors() throws Exception {
		driver.send(post(MINE), """
				{"categoryCode":"ROCKET","plateCode":"--","plateRegion":"12","plateNumber":"ABC","make":"Toyota",
				 "model":"Vitz","colourEn":"White","modelYear":%d,"relation":"OWNER"}"""
			.formatted(Year.now().getValue() + 3))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("categoryCode", "plateCode", "plateRegion",
					"plateNumber", "modelYear")));
		driver.send(post(MINE), "{\"categoryCode\":\"CAR\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void aTakenPlateIsAFieldErrorThatRevealsNothing() throws Exception {
		String number = number();
		UUID id = register(driver, number);
		Driver stranger = driver();
		String pending = body(stranger.send(post(MINE), json("3", "aa", number.toLowerCase(), "AUTHORISED_DRIVER"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors.length()").value(1))
			.andExpect(jsonPath("$.errors[0].field").value("plateNumber")));
		approve(id);
		String approved = body(stranger.send(post(MINE), json("3", "አአ", number, "OWNER"))
			.andExpect(status().isBadRequest()));
		assertThat(withoutCorrelationId(approved)).isEqualTo(withoutCorrelationId(pending));
		assertThat(pending).doesNotContain(id.toString(), driver.id().toString());
		stranger.send(get(MINE)).andExpect(jsonPath("$.length()").value(0));
		assertThat(vehicles.find(id).orElseThrow().drivers()).hasSize(1);
		// Nor by changing the plate of their own vehicle.
		UUID other = register(stranger, number());
		stranger.send(patch(MINE + "/" + other), "{\"plateNumber\":\"" + number + "\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("plateNumber"));
	}

	@Test
	void onlyOneOfTwoSimultaneousRegistrationsWins() throws Exception {
		String number = number();
		Driver other = driver();
		List<Integer> results = together(
				() -> driver.send(post(MINE), json("3", "AA", number, "OWNER")).andReturn().getResponse().getStatus(),
				() -> other.send(post(MINE), json("3", "AA", number, "OWNER")).andReturn().getResponse().getStatus());
		assertThat(results).containsExactlyInAnyOrder(201, 400);
	}

	@Test
	void aRejectedRegistrationDoesNotHoldThePlate() throws Exception {
		String number = number();
		UUID squatted = register(driver, number);
		tx.executeWithoutResult(s -> vehicles.reject(squatted, "Libre is in another name", officer.id()));
		Driver real = driver();
		UUID id = register(real, number);
		driver.send(patch(MINE + "/" + squatted), "{\"make\":\"Suzuki\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("plateNumber"));
		assertThatThrownBy(() -> tx.executeWithoutResult(s -> vehicles.approve(squatted, 4, officer.id())))
			.isInstanceOf(ApiException.class)
			.hasMessage("INVALID_STATE");
		approve(id);
	}

	@Test
	void aDriverChangesOnlyTheirOwnUnapprovedVehicle() throws Exception {
		UUID id = register(driver, number());
		driver().send(patch(MINE + "/" + id), "{\"make\":\"Mine\"}").andExpect(status().isNotFound());
		driver.send(patch(MINE + "/" + id), "{\"colourAm\":\"ነጭ\",\"relation\":\"AUTHORISED_DRIVER\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.colourAm").value("ነጭ"))
			.andExpect(jsonPath("$.make").value("Toyota"))
			.andExpect(jsonPath("$.relation").value("AUTHORISED_DRIVER"));

		tx.executeWithoutResult(s -> vehicles.reject(id, "Photo is blurred", officer.id()));
		driver.send(get(MINE))
			.andExpect(jsonPath("$[0].status").value("REJECTED"))
			.andExpect(jsonPath("$[0].reviewNote").value("Photo is blurred"));
		driver.send(patch(MINE + "/" + id), "{\"colourAm\":\"\"}")
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.reviewNote").doesNotExist())
			.andExpect(jsonPath("$.colourAm").doesNotExist());

		approve(id);
		driver.send(patch(MINE + "/" + id), "{\"make\":\"Suzuki\"}")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		assertThat(auditActions(id.toString())).containsExactly("VEHICLE_REGISTERED", "VEHICLE_UPDATED",
				"VEHICLE_REJECTED", "VEHICLE_UPDATED", "VEHICLE_APPROVED");
	}

	@Test
	void approvalNeedsATransactionValidSeatsAndAnOpenVehicle() throws Exception {
		UUID id = register(driver, number());
		assertThatThrownBy(() -> vehicles.approve(id, 4, officer.id()))
			.isInstanceOf(IllegalTransactionStateException.class);
		assertThatThrownBy(() -> tx.executeWithoutResult(s -> vehicles.approve(id, 0, officer.id())))
			.hasMessage("VALIDATION_FAILED");
		VehicleView approved = approve(id);
		assertThat(approved.approvedPassengerSeats()).isEqualTo(4);
		assertThat(approved.drivers()).singleElement().satisfies(d -> assertThat(d.active()).isTrue());
		assertThat(approved.createdAt()).isNotNull();
		assertThatThrownBy(() -> approve(id)).hasMessage("INVALID_STATE");
		assertThatThrownBy(() -> tx.executeWithoutResult(s -> vehicles.reject(id, "no", officer.id())))
			.hasMessage("INVALID_STATE");
	}

	@Test
	void staffSuspendAndReinstate() throws Exception {
		UUID id = register(driver, number());
		String operations = new StaffTokens(db, tokens).staffToken("OPERATIONS_MANAGER");
		staff(operations, post(ADMIN + "/" + id + "/suspend"), "{\"reason\":\"Accident\"}").andExpect(status().isConflict());
		approve(id);
		staff(operations, post(ADMIN + "/" + id + "/suspend"), "{\"reason\":\" \"}").andExpect(status().isBadRequest());
		staff(operations, post(ADMIN + "/" + id + "/suspend"), "{\"reason\":\"Accident\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("SUSPENDED"))
			.andExpect(jsonPath("$.reviewNote").value("Accident"))
			.andExpect(jsonPath("$.relation").value("OWNER"))
			.andExpect(jsonPath("$.drivers[0].driverId").value(driver.id().toString()))
			.andExpect(jsonPath("$.drivers[0].status").value("ACTIVE"))
			.andExpect(jsonPath("$.createdAt").exists());
		staff(operations, post(ADMIN + "/" + id + "/reinstate"), "")
			.andExpect(jsonPath("$.status").value("APPROVED"))
			.andExpect(jsonPath("$.approvedPassengerSeats").value(4))
			.andExpect(jsonPath("$.reviewNote").doesNotExist());
		staff(operations, post(ADMIN + "/" + id + "/reinstate"), "").andExpect(status().isConflict());
		staff(operations, get(ADMIN + "/" + UUID.randomUUID()), "").andExpect(status().isNotFound());
		assertThat(auditActions(id.toString())).endsWith("VEHICLE_SUSPENDED", "VEHICLE_REINSTATED");
	}

	@Test
	void vehiclesNeedAVerificationOrOperationsRole() throws Exception {
		UUID id = register(driver, number());
		StaffTokens staff = new StaffTokens(db, tokens);
		for (String token : List.of(staff.staffToken("PLATFORM_ADMIN"), staff.staffToken("SUPPORT_AGENT"))) {
			staff(token, get(ADMIN), "").andExpect(status().isForbidden());
			staff(token, get(ADMIN + "/" + id), "").andExpect(status().isForbidden());
			staff(token, post(ADMIN + "/" + id + "/suspend"), "{\"reason\":\"x\"}").andExpect(status().isForbidden());
			staff(token, post(ADMIN + "/" + id + "/reinstate"), "").andExpect(status().isForbidden());
		}
		staff("Bearer " + driver.token(), get(ADMIN), "").andExpect(status().isUnauthorized());
		// Adding a driver is a verification decision.
		staff(staff.staffToken("OPERATIONS_MANAGER"), post(ADMIN + "/" + id + "/drivers"),
				"{\"driverId\":\"" + driver.id() + "\",\"reason\":\"x\"}")
			.andExpect(status().isForbidden());
	}

	@Test
	void theListFiltersSearchesAndPages() throws Exception {
		String make = "Make" + digits();
		String number = number();
		UUID first = register(driver, number, make);
		UUID second = register(driver, number(), make);
		UUID third = register(driver, number(), make);
		approve(third);
		String page = body(list("query", make, "limit", "2").andExpect(jsonPath("$.items.length()").value(2)));
		assertThat(JsonPath.<List<String>>read(page, "$.items[*].id")).containsExactly(first.toString(), second.toString());
		list("query", make, "limit", "2", "cursor", JsonPath.read(page, "$.nextCursor"))
			.andExpect(jsonPath("$.items[*].id").value(third.toString()))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
		list("query", make, "status", "APPROVED").andExpect(jsonPath("$.items[*].id").value(third.toString()));
		list("query", "3 አአ " + number.toLowerCase()).andExpect(jsonPath("$.items[*].id").value(first.toString()));
		list("cursor", "nonsense").andExpect(status().isBadRequest());
	}

	@Test
	void anOfficerAddsAndRemovesASecondDriver() throws Exception {
		UUID id = register(driver, number());
		Driver second = driver();
		String add = "{\"driverId\":\"" + second.id() + "\",\"reason\":\"Owner's letter seen\"}";
		staff(officer.bearer(), post(ADMIN + "/" + id + "/drivers"), add).andExpect(status().isConflict());
		approve(id);
		staff(officer.bearer(), post(ADMIN + "/" + id + "/drivers"),
				"{\"driverId\":\"" + UUID.randomUUID() + "\",\"reason\":\"x\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("driverId"));
		staff(officer.bearer(), post(ADMIN + "/" + id + "/drivers"), add).andExpect(status().isOk())
			.andExpect(jsonPath("$.drivers.length()").value(2));
		staff(officer.bearer(), post(ADMIN + "/" + id + "/drivers"), add).andExpect(status().isConflict());
		second.send(get(MINE))
			.andExpect(jsonPath("$[0].relation").value("AUTHORISED_DRIVER"))
			.andExpect(jsonPath("$[0].registeredByMe").value(false));
		driver.send(get(MINE)).andExpect(jsonPath("$[0].registeredByMe").value(true));
		assertThat(vehicles.ofDriver(second.id()).getFirst().drivers()).hasSize(2);
		// Driving it does not include changing it.
		second.send(patch(MINE + "/" + id), "{\"make\":\"Mine\"}")
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_OWNER"));

		String reason = "{\"reason\":\"Left the company\"}";
		staff(officer.bearer(), post(ADMIN + "/" + id + "/drivers/" + driver.id() + "/revoke"), reason)
			.andExpect(status().isConflict());
		staff(officer.bearer(), post(ADMIN + "/" + id + "/drivers/" + second.id() + "/revoke"), reason)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.drivers[?(@.driverId=='" + second.id() + "')].status").value("REVOKED"));
		second.send(get(MINE)).andExpect(jsonPath("$.length()").value(0));
		staff(officer.bearer(), post(ADMIN + "/" + id + "/drivers/" + second.id() + "/revoke"), reason)
			.andExpect(status().isNotFound());
		// The same day again.
		staff(officer.bearer(), post(ADMIN + "/" + id + "/drivers"), add).andExpect(status().isOk());
		second.send(get(MINE)).andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void probingPlatesIsRateLimited() throws Exception {
		String number = number();
		register(driver(), number);
		for (int i = 0; i < 20; i++) {
			driver.send(post(MINE), json("3", "AA", number, "OWNER")).andExpect(status().isBadRequest());
		}
		driver.send(post(MINE), json("3", "AA", number, "OWNER")).andExpect(status().isTooManyRequests());
	}

	// --- helpers

	private VehicleView approve(UUID id) {
		return tx.execute(s -> vehicles.approve(id, 4, officer.id()));
	}

	private UUID register(Driver by, String number) throws Exception {
		return register(by, number, "Toyota");
	}

	private UUID register(Driver by, String number, String make) throws Exception {
		String body = body(by.send(post(MINE), json("3", "AA", number, "OWNER").replace("Toyota", make))
			.andExpect(status().isCreated()));
		return UUID.fromString(JsonPath.read(body, "$.id"));
	}

	private static String json(String code, String region, String number, String relation) {
		return """
				{"categoryCode":"CAR","plateCode":"%s","plateRegion":"%s","plateNumber":"%s","make":"Toyota",
				 "model":"Vitz","colourEn":"White","modelYear":2015,"relation":"%s"}"""
			.formatted(code, region, number, relation);
	}

	private ResultActions list(String... params) throws Exception {
		MockHttpServletRequestBuilder request = get(ADMIN);
		for (int i = 0; i < params.length; i += 2) {
			request.param(params[i], params[i + 1]);
		}
		return staff(officer.bearer(), request, "");
	}

	private ResultActions staff(String bearer, MockHttpServletRequestBuilder request, String json) throws Exception {
		return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.content(json));
	}

	private Driver driver() {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164) VALUES (?, ?)", id,
				"+2519" + "%08d".formatted(ThreadLocalRandom.current().nextInt(100_000_000)));
		return new Driver(id, tokens.issueForUser(id, List.of("PASSENGER")).value());
	}

	private List<String> auditActions(String vehicleId) {
		return db.resultQuery("SELECT action FROM admin.audit_logs WHERE target_id = ? ORDER BY id", vehicleId)
			.fetch(0, String.class);
	}

	@SafeVarargs
	private static <T> List<T> together(Callable<T>... calls) throws Exception {
		try (var pool = Executors.newFixedThreadPool(calls.length)) {
			return pool.invokeAll(List.of(calls)).stream().map(future -> future.resultNow()).toList();
		}
	}

	private static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString();
	}

	private static String withoutCorrelationId(String problem) {
		return problem.replaceAll("\"correlationId\":\"[^\"]*\"", "");
	}

	private static String digits() {
		return "%06d".formatted(ThreadLocalRandom.current().nextInt(1_000_000));
	}

	private static String number() {
		return "B" + digits();
	}

	private final class Driver {

		private final UUID id;

		private final String token;

		Driver(UUID id, String token) {
			this.id = id;
			this.token = token;
		}

		UUID id() {
			return id;
		}

		String token() {
			return token;
		}

		ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
			return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
		}

		ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
			return send(request.contentType(MediaType.APPLICATION_JSON).content(json));
		}

	}

}
