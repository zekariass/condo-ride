package com.condoride.api.driver;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.driver.DriverApi.Driver;
import com.condoride.api.driver.application.DocumentExpiryJob;
import com.condoride.api.driver.application.DriverEvents.DocumentExpired;
import com.condoride.api.driver.application.DriverEvents.DocumentExpiring;
import com.condoride.api.driver.application.DriverEvents.DocumentReviewed;
import com.condoride.api.driver.application.DriverEvents.DriverStatusChanged;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.CronTrigger;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.driver.DriverApi.document;
import static com.condoride.api.driver.DriverApi.today;
import static com.condoride.api.driver.DriverApi.uniqueNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The officers' side, capabilities (AC-22) and the daily expiry round. */
@IntegrationTest
class DriverVerificationTests {

	private static final String REASON = "{\"reason\":\"Not readable\"}";

	private static final List<String> CAN_PUBLISH = List.of("CAN_PUBLISH_RIDES");

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	InMemoryObjectStorage storage;

	@Autowired
	DriverEventProbe events;

	@Autowired
	AutowireCapableBeanFactory beans;

	@Autowired
	Scheduler scheduler;

	DriverApi api;

	@BeforeEach
	void setUp() {
		api = new DriverApi(mvc, db, tokens, storage);
	}

	@Test
	void anOfficerApprovesADriverAndAVehicleEndToEnd() throws Exception {
		Driver driver = api.applicant();
		UUID vehicle = api.vehicle(driver, "CAR", "OWNER");
		String licence = uniqueNumber();
		for (String type : List.of("PHOTO", "NATIONAL_ID", "OPERATING_LICENCE")) {
			api.upload(driver, type, null);
		}
		String licenceId = api.upload(driver, document("DRIVING_LICENCE", null, licence, today().plusYears(1)));
		for (String type : DriverApi.VEHICLE_DOCUMENTS) {
			api.upload(driver, type, vehicle);
		}
		api.as(driver, post("/v1/driver/application/submit"), "").andExpect(status().isOk());

		decide(driver, "start-review", "").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("UNDER_REVIEW"))
			.andExpect(jsonPath("$.name").value("Hana Bekele"))
			.andExpect(jsonPath("$.phoneMasked").value(containsString("****")))
			.andExpect(content().string(not(containsString(driver.phone()))))
			.andExpect(jsonPath("$.canApprove").value(false))
			.andExpect(jsonPath("$.blockers", hasItem("Driving licence: waiting for a decision.")))
			.andExpect(jsonPath("$.documents[?(@.type == 'DRIVING_LICENCE')].document.documentNumber", contains(licence)));

		approveVehicle(vehicle, 4).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"))
			.andExpect(jsonPath("$.detail").value(containsString("Libre")));
		decide(driver, "approve", "").andExpect(status().isConflict())
			.andExpect(jsonPath("$.blockers", not(hasSize(0))));

		api.officer(get("/admin/v1/documents/" + licenceId + "/view"), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.contentType").value("image/jpeg"))
			.andExpect(jsonPath("$.expiresAt").isNotEmpty());
		api.approvePendingDocuments(driver);
		decide(driver, "approve", "").andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value(containsString("no approved vehicle")));

		approveVehicle(vehicle, 0).andExpect(status().isBadRequest());
		approveVehicle(vehicle, 5).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("passengerSeats"));
		approveVehicle(vehicle, 4).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("APPROVED"))
			.andExpect(jsonPath("$.approvedPassengerSeats").value(4))
			.andExpect(jsonPath("$.drivers[0].driverId").value(driver.id().toString()))
			.andExpect(jsonPath("$.drivers[0].status").value("ACTIVE"))
			.andExpect(jsonPath("$.createdAt").isNotEmpty());
		approveVehicle(vehicle, 4).andExpect(status().isConflict());

		assertThat(api.capabilities(driver)).isEmpty();
		decide(driver, "approve", "").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("APPROVED"))
			.andExpect(jsonPath("$.blockers", hasSize(0)))
			.andExpect(jsonPath("$.history[*].to", contains("APPLICANT", "SUBMITTED", "UNDER_REVIEW", "APPROVED")))
			.andExpect(jsonPath("$.history[*].actorType", contains("USER", "USER", "STAFF", "STAFF")))
			.andExpect(jsonPath("$.history[3].actorName").value("Test Staff"))
			.andExpect(jsonPath("$.history[1].actorName").value("Hana Bekele"));

		// A phone that revalidates its copy from before the approval must still get the new role, never 304.
		int version = db.fetchValue("SELECT version FROM identity.users WHERE id = ?", driver.id()) instanceof Number n
				? n.intValue() : -1;
		api.as(driver, get("/v1/me").header("If-None-Match", "\"" + version + "\""), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.version").value(version))
			.andExpect(jsonPath("$.roles", contains("DRIVER", "PASSENGER")))
			.andExpect(jsonPath("$.capabilities", contains("CAN_PUBLISH_RIDES")));
		api.profile(driver)
			.andExpect(jsonPath("$.approvedAt").isNotEmpty())
			.andExpect(jsonPath("$.capabilities", contains("CAN_PUBLISH_RIDES")));

		// Every staff action left an audit row, without the number.
		List<String> actions = db.fetch("SELECT DISTINCT action FROM admin.audit_logs WHERE actor_id = ?", api.officer.id())
			.getValues(0, String.class);
		assertThat(actions).contains("DRIVER_VIEWED", "DRIVER_REVIEW_STARTED", "DRIVER_DOCUMENT_VIEWED",
				"DRIVER_DOCUMENT_APPROVED", "DRIVER_APPROVED");
		assertThat(db.fetch("SELECT coalesce(before::text, '') || coalesce(after::text, '') FROM admin.audit_logs "
				+ "WHERE actor_id = ?", api.officer.id()).getValues(0, String.class))
			.noneMatch(row -> row.contains(licence));

		await(() -> events.received()
			.stream()
			.anyMatch(event -> event instanceof DriverStatusChanged changed && changed.driverId().equals(driver.id())
					&& changed.to() == DriverStatus.APPROVED));
		await(() -> events.received()
			.stream()
			.filter(event -> event instanceof DocumentReviewed reviewed && reviewed.driverId().equals(driver.id()))
			.count() == 8);
	}

	@Test
	void everyOtherTransitionIsRefused() throws Exception {
		List<String> all = List.of("start-review", "request-changes", "approve", "reject", "suspend", "reinstate");
		Driver applicant = api.applicant();
		refuseAll(applicant, all);
		Driver driver = api.submitted();
		refuseAll(driver, all.stream().filter(action -> !action.equals("start-review")).toList());
		decide(driver, "start-review", "").andExpect(status().isOk());
		refuseAll(driver, List.of("start-review", "suspend", "reinstate", "approve"));

		Driver rejected = api.submitted();
		decide(rejected, "start-review", "").andExpect(status().isOk());
		decide(rejected, "reject", REASON).andExpect(status().isOk()).andExpect(jsonPath("$.reviewNote").value("Not readable"));
		refuseAll(rejected, all);
		api.as(rejected, post("/v1/driver/documents"), document("PHOTO", null)).andExpect(status().isConflict());
		api.as(rejected, patch("/v1/driver/profile"), "{\"licenceGrade\":\"4\"}").andExpect(status().isConflict());

		Driver approved = api.approved();
		refuseAll(approved, List.of("start-review", "request-changes", "approve", "reject", "reinstate"));
		decide(approved, "suspend", REASON).andExpect(status().isOk());
		refuseAll(approved, List.of("start-review", "request-changes", "approve", "reject", "suspend"));
	}

	@Test
	void requestedChangesGoBackToTheDriverAndForward() throws Exception {
		Driver driver = api.submitted();
		String photo = api.documentId(driver, "PHOTO");
		// Not before the review has started.
		decideDocument(photo, "reject", REASON).andExpect(status().isConflict());
		decide(driver, "start-review", "").andExpect(status().isOk());
		decideDocument(photo, "reject", "{\"reason\":\" \"}").andExpect(status().isBadRequest());
		decideDocument(photo, "reject", REASON).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("REJECTED"))
			.andExpect(jsonPath("$.rejectionReason").value("Not readable"));
		decideDocument(photo, "approve", "").andExpect(status().isConflict());
		decide(driver, "request-changes", "{\"note\":\"Send a new photo\"}").andExpect(status().isOk());

		api.profile(driver)
			.andExpect(jsonPath("$.status").value("CHANGES_REQUESTED"))
			.andExpect(jsonPath("$.reviewNote").value("Send a new photo"))
			.andExpect(jsonPath("$.missing", contains("PHOTO")))
			.andExpect(jsonPath("$.canSubmit").value(false));
		api.upload(driver, "PHOTO", null);
		api.as(driver, post("/v1/driver/application/submit"), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reviewNote").doesNotExist());
	}

	@Test
	void rolesAreSeparate() throws Exception {
		Driver driver = api.submitted();
		String document = api.documentId(driver, "PHOTO");
		UUID vehicle = api.firstVehicle(driver);
		String driverPath = "/admin/v1/drivers/" + driver.id();
		List<String> reads = List.of("/admin/v1/drivers", "/admin/v1/drivers/counts", driverPath,
				"/admin/v1/documents/" + document + "/view");
		List<String> decisions = List.of(driverPath + "/start-review", driverPath + "/request-changes",
				driverPath + "/approve", driverPath + "/reject", "/admin/v1/documents/" + document + "/approve",
				"/admin/v1/documents/" + document + "/reject", "/admin/v1/vehicles/" + vehicle + "/approve",
				"/admin/v1/vehicles/" + vehicle + "/reject");
		String anyBody = "{\"reason\":\"x\",\"note\":\"x\",\"passengerSeats\":4}";

		StaffTokens.Staff operations = api.staff("OPERATIONS_MANAGER");
		for (String path : reads) {
			api.send(operations.bearer(), get(path), "").andExpect(status().isOk());
			api.send(driver.bearer(), get(path), "").andExpect(status().isUnauthorized());
		}
		for (String path : decisions) {
			api.send(operations.bearer(), post(path), anyBody).andExpect(status().isForbidden());
		}
		for (String role : List.of("PLATFORM_ADMIN", "SUPPORT_AGENT", "FINANCE_OFFICER")) {
			String bearer = api.staff(role).bearer();
			for (String path : reads) {
				api.send(bearer, get(path), "").andExpect(status().isForbidden());
			}
			for (String path : decisions) {
				api.send(bearer, post(path), anyBody).andExpect(status().isForbidden());
			}
			api.send(bearer, post(driverPath + "/suspend"), REASON).andExpect(status().isForbidden());
			api.send(bearer, post(driverPath + "/reinstate"), "").andExpect(status().isForbidden());
		}
		Driver approved = api.approved();
		api.send(operations.bearer(), post("/admin/v1/drivers/" + approved.id() + "/suspend"), REASON)
			.andExpect(status().isOk());
		api.send(operations.bearer(), post("/admin/v1/drivers/" + approved.id() + "/reinstate"), "")
			.andExpect(status().isOk());
		for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.POST)) {
			String path = method == HttpMethod.GET ? driverPath : driverPath + "/start-review";
			mvc.perform(request(method, path)).andExpect(status().isUnauthorized());
		}
	}

	@Test
	void suspensionAndReinstatementSwitchTheCapability() throws Exception {
		Driver driver = api.approved();
		assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);
		decide(driver, "suspend", "{\"reason\":\"Safety report\"}").andExpect(status().isOk());
		api.profile(driver)
			.andExpect(jsonPath("$.status").value("SUSPENDED"))
			.andExpect(jsonPath("$.suspensionReason").value("Safety report"))
			.andExpect(jsonPath("$.capabilities", hasSize(0)));
		api.as(driver, get("/v1/me"), "").andExpect(jsonPath("$.roles", hasItem("DRIVER")));
		decide(driver, "reinstate", "").andExpect(status().isOk())
			.andExpect(jsonPath("$.suspensionReason").doesNotExist());
		assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);
	}

	@Test
	void anExpiredDocumentBlocksPublishingAtOnce() throws Exception {
		for (String type : List.of("DRIVING_LICENCE", "THIRD_PARTY_INSURANCE")) {
			Driver driver = api.approved();
			api.setExpiry(driver, type, today());
			assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);
			api.setExpiry(driver, type, today().minusDays(1));
			assertThat(api.capabilities(driver)).isEmpty();
			api.profile(driver)
				.andExpect(jsonPath("$.documents[?(@.type == '" + type + "')].document.status", contains("EXPIRED")));
		}
		Driver corrected = api.approved();
		decideDocument(api.documentId(corrected, "LIBRE"), "reject", REASON).andExpect(status().isOk());
		assertThat(api.capabilities(corrected)).isEmpty();
	}

	@Test
	void aRenewalKeepsTheOldDocumentUntilItIsApproved() throws Exception {
		Driver driver = api.approved();
		String old = api.documentId(driver, "DRIVING_LICENCE");
		String rejected = api.upload(driver, "DRIVING_LICENCE", null);
		assertThat(api.documentId(driver, "DRIVING_LICENCE")).isEqualTo(rejected);
		assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);
		decideDocument(rejected, "reject", REASON).andExpect(status().isOk());
		assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);
		String renewed = api.upload(driver, "DRIVING_LICENCE", null);
		decideDocument(renewed, "approve", "{\"expiresOn\":\"" + today().minusDays(1) + "\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("expiresOn"));
		decideDocument(renewed, "approve", "{\"expiresOn\":\"" + today().plusYears(4) + "\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.expiresOn").value(today().plusYears(4).toString()));
		assertThat(statusOf(old)).isEqualTo("SUPERSEDED");
		assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);
	}

	@Test
	void theDailyRoundSuspendsOnceAndANewDocumentLeadsBack() throws Exception {
		Driver driver = api.approved();
		String old = api.documentId(driver, "DRIVING_LICENCE");
		Driver untouched = api.approved();
		api.setExpiry(driver, "DRIVING_LICENCE", today().minusDays(1));
		runDailyRound();
		runDailyRound();
		assertThat(statusOf(old)).isEqualTo("EXPIRED");
		api.profile(untouched).andExpect(jsonPath("$.status").value("APPROVED"));
		api.profile(driver)
			.andExpect(jsonPath("$.status").value("SUSPENDED"))
			.andExpect(jsonPath("$.suspensionReason").value("DOCUMENT_EXPIRED: DRIVING_LICENCE"));
		String detail = api.detail(driver);
		assertThat(JsonPath.<List<String>>read(detail, "$.history[?(@.to == 'SUSPENDED')].actorType"))
			.containsExactly("SYSTEM");
		await(() -> count(DocumentExpired.class, driver) == 1);

		decide(driver, "reinstate", "").andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value(containsString("Driving licence: expired")));
		String renewed = api.upload(driver, "DRIVING_LICENCE", null);
		decide(driver, "reinstate", "").andExpect(status().isConflict());
		decideDocument(renewed, "approve", "").andExpect(status().isOk());
		api.profile(driver).andExpect(jsonPath("$.status").value("SUSPENDED"));
		decide(driver, "reinstate", "").andExpect(status().isOk());
		assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);
		runDailyRound();
		api.profile(driver).andExpect(jsonPath("$.status").value("APPROVED"));
	}

	@Test
	void anExpiredVehicleDocumentSuspendsOnlyWithoutAnotherVehicle() throws Exception {
		Driver driver = api.approved();
		UUID second = api.vehicle(driver, "CAR", "OWNER");
		List<String> documents = new ArrayList<>();
		for (String type : DriverApi.VEHICLE_DOCUMENTS) {
			documents.add(api.upload(driver, type, second));
		}
		for (String id : documents) {
			decideDocument(id, "approve", "").andExpect(status().isOk());
		}
		approveVehicle(second, 3).andExpect(status().isOk());
		String insurance = documents.get(DriverApi.VEHICLE_DOCUMENTS.indexOf("THIRD_PARTY_INSURANCE"));
		db.execute("UPDATE driver.verification_documents SET expires_on = ?::date WHERE id = ?::uuid",
				today().minusDays(1).toString(), insurance);
		runDailyRound();
		api.profile(driver).andExpect(jsonPath("$.status").value("APPROVED"));
		assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);
		api.setExpiry(driver, "THIRD_PARTY_INSURANCE", today().minusDays(1));
		runDailyRound();
		api.profile(driver)
			.andExpect(jsonPath("$.suspensionReason").value("DOCUMENT_EXPIRED: THIRD_PARTY_INSURANCE"));
	}

	@Test
	void remindersAreRecordedOncePerThreshold() throws Exception {
		Driver driver = api.approved();
		int[][] daysLeftAndReminder = { { 31, 0 }, { 30, 30 }, { 20, 30 }, { 14, 14 }, { 2, 3 } };
		List<Integer> expected = new ArrayList<>();
		for (int[] step : daysLeftAndReminder) {
			api.setExpiry(driver, "OPERATING_LICENCE", today().plusDays(step[0]));
			runDailyRound();
			runDailyRound();
			if (step[1] != 0 && !expected.contains(step[1])) {
				expected.add(step[1]);
			}
			await(() -> count(DocumentExpiring.class, driver) == expected.size());
		}
		assertThat(expected).containsExactly(30, 14, 3);
		assertThat(events.received()
			.stream()
			.filter(DocumentExpiring.class::isInstance)
			.map(DocumentExpiring.class::cast)
			.filter(event -> event.driverId().equals(driver.id()))
			.map(DocumentExpiring::reminderDays)).containsExactlyInAnyOrder(30, 14, 3);
	}

	@Test
	void theDailyRoundRemovesUploadObjectsButKeepsSubmittedFiles() throws Exception {
		Driver driver = api.applicant();
		String submitted = api.upload(driver, "PHOTO", null);
		String abandoned = api.startUpload(driver, document("NATIONAL_ID", null), DriverApi.jpeg(2048));
		List<String> uploadKeys = db
			.fetch("SELECT upload_key FROM driver.verification_documents WHERE uploaded_by = ?", driver.id())
			.getValues(0, String.class);
		db.execute("UPDATE driver.verification_documents SET created_at = now() - interval '25 hours' WHERE uploaded_by = ?",
				driver.id());
		runDailyRound();
		assertThat(uploadKeys).hasSize(2).noneMatch(storage::contains);
		assertThat(statusOf(submitted)).isEqualTo("PENDING");
		assertThat(statusOf(abandoned)).isEqualTo("SUPERSEDED");
		assertThat(storage.contains((String) db.fetchValue(
				"SELECT storage_key FROM driver.verification_documents WHERE id = ?", UUID.fromString(submitted)))).isTrue();
	}

	@Test
	void theDailyRoundRunsAfterMidnightInAddisAbaba() throws Exception {
		CronTrigger trigger = (CronTrigger) scheduler.getTrigger(TriggerKey.triggerKey("document-expiry", "driver"));
		assertThat(trigger.getCronExpression()).isEqualTo("0 10 0 ? * *");
		assertThat(trigger.getTimeZone().getID()).isEqualTo("Africa/Addis_Ababa");
	}

	@Test
	void twoOfficersCannotBothDecide() throws Exception {
		StaffTokens.Staff second = api.staff("VERIFICATION_OFFICER");
		for (int i = 0; i < 5; i++) {
			Driver driver = api.readyForApproval();
			assertThat(Race.run(() -> decide(driver, "approve", ""),
					() -> api.send(second.bearer(), post("/admin/v1/drivers/" + driver.id() + "/reject"), REASON)))
				.containsExactlyInAnyOrder(200, 409);

			Driver other = api.submitted();
			decide(other, "start-review", "").andExpect(status().isOk());
			String document = api.documentId(other, "PHOTO");
			assertThat(Race.run(() -> decideDocument(document, "approve", ""),
					() -> api.send(second.bearer(), post("/admin/v1/documents/" + document + "/approve"), "")))
				.containsExactlyInAnyOrder(200, 409);
		}
	}

	@Test
	void repeatedSubmissionsAtTheSameTimeKeepOneFile() throws Exception {
		Driver driver = api.applicant();
		String document = api.startUpload(driver, document("PHOTO", null), DriverApi.jpeg(2048));
		int objects = storage.size();
		assertThat(Race.run(() -> api.submitDocument(driver, document), () -> api.submitDocument(driver, document)))
			.containsExactly(200, 200);
		assertThat(storage.size()).isEqualTo(objects + 1);
	}

	@Test
	void theQueueIsOldestFirstPagedAndSearchable() throws Exception {
		String name = "Q" + Long.toString(System.nanoTime(), 36).replaceAll("[0-9]", "x");
		List<String> submitted = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			Driver driver = api.submitted();
			db.execute("UPDATE driver.driver_profiles SET first_name = ? WHERE user_id = ?", name, driver.id());
			submitted.add(driver.id().toString());
		}
		Driver notSubmitted = api.applicant();
		api.as(notSubmitted, patch("/v1/driver/profile"), "{\"firstName\":\"" + name + "\"}").andExpect(status().isOk());
		submitted.add(notSubmitted.id().toString());

		List<String> seen = new ArrayList<>();
		String cursor = null;
		do {
			var request = get("/admin/v1/drivers").param("query", name.toLowerCase()).param("limit", "2");
			String page = DriverApi
				.body(api.officer(cursor == null ? request : request.param("cursor", cursor), "").andExpect(status().isOk()));
			seen.addAll(JsonPath.<List<String>>read(page, "$.items[*].id"));
			cursor = page.contains("nextCursor") ? JsonPath.read(page, "$.nextCursor") : null;
		}
		while (cursor != null);
		assertThat(seen).isEqualTo(submitted);

		api.officer(get("/admin/v1/drivers").param("query", name).param("status", "SUBMITTED"), "")
			.andExpect(jsonPath("$.items", hasSize(3)))
			.andExpect(jsonPath("$.items[0].documentsRequired").value(8))
			.andExpect(jsonPath("$.items[0].documentsApproved").value(0))
			.andExpect(jsonPath("$.items[0].vehicle.categoryCode").value("CAR"))
			.andExpect(jsonPath("$.items[0].vehicle.plate").value(containsString("AA")));
		api.officer(get("/admin/v1/drivers").param("query", notSubmitted.phone().replace("+251", "0")), "")
			.andExpect(jsonPath("$.items[*].id", contains(notSubmitted.id().toString())));
		api.officer(get("/admin/v1/drivers").param("query", "100%"), "").andExpect(jsonPath("$.items", hasSize(0)));
		api.officer(get("/admin/v1/drivers").param("cursor", "bm9wZQ"), "").andExpect(status().isBadRequest());
		api.officer(get("/admin/v1/drivers/counts"), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(8))
			.andExpect(jsonPath("$.DEACTIVATED").isNumber());
		api.officer(get("/admin/v1/drivers/" + UUID.randomUUID()), "").andExpect(status().isNotFound());
		api.officer(get("/admin/v1/documents/" + UUID.randomUUID() + "/view"), "").andExpect(status().isNotFound());
		approveVehicle(UUID.randomUUID(), 4).andExpect(status().isNotFound());
	}

	@Test
	void aRejectedVehicleShowsItsReason() throws Exception {
		Driver driver = api.submitted();
		UUID vehicle = api.firstVehicle(driver);
		api.officer(post("/admin/v1/vehicles/" + vehicle + "/reject"), REASON)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("REJECTED"));
		api.profile(driver)
			.andExpect(jsonPath("$.vehicles[0].reviewNote").value("Not readable"))
			.andExpect(jsonPath("$.missing", contains("vehicle")));
	}

	@Test
	void changedVehicleDetailsReopenItsDocuments() throws Exception {
		Driver driver = api.submitted();
		decide(driver, "start-review", "").andExpect(status().isOk());
		api.approvePendingDocuments(driver);
		UUID vehicle = api.firstVehicle(driver);
		changePlate(driver, vehicle);

		assertThat(documentStatuses(api.detail(driver), "VEHICLE")).hasSize(4).containsOnly("PENDING");
		assertThat(documentStatuses(api.detail(driver), "DRIVER")).containsOnly("APPROVED");
		assertThat(documentStatuses(DriverApi.body(api.profile(driver)), "VEHICLE")).containsOnly("PENDING");
		approveVehicle(vehicle, 4).andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value(containsString("Libre")));

		api.approvePendingDocuments(driver);
		approveVehicle(vehicle, 4).andExpect(status().isOk());
		decide(driver, "approve", "").andExpect(status().isOk());
		assertThat(api.capabilities(driver)).isEqualTo(CAN_PUBLISH);

		// Reviews older than the vehicle's details count nowhere, whatever led to them.
		db.execute("UPDATE driver.verification_documents SET reviewed_at = now() - interval '1 day' WHERE owner_id = ?",
				vehicle);
		assertThat(api.capabilities(driver)).isEmpty();
		decide(driver, "suspend", REASON).andExpect(status().isOk());
		decide(driver, "reinstate", "").andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value(containsString("Libre")));
	}

	@Test
	void aSecondDriverBringsOnlyTheirOwnAuthorisation() throws Exception {
		Driver owner = api.approved();
		UUID vehicle = api.firstVehicle(owner);
		Driver second = linked(vehicle);
		Driver third = linked(vehicle);

		api.profile(owner).andExpect(jsonPath("$.vehicles[0].registeredByMe").value(true));
		api.profile(second)
			.andExpect(jsonPath("$.vehicles[0].registeredByMe").value(false))
			.andExpect(jsonPath("$.vehicles[0].relation").value("AUTHORISED_DRIVER"))
			.andExpect(jsonPath("$.documents[?(@.ownerType == 'VEHICLE')].type", contains("OWNER_AUTHORISATION")))
			.andExpect(jsonPath("$.missing", contains("OWNER_AUTHORISATION")));
		for (String type : DriverApi.VEHICLE_DOCUMENTS) {
			api.as(second, post("/v1/driver/documents"), document(type, vehicle))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("vehicleId"));
		}

		String letter = api.upload(second, "OWNER_AUTHORISATION", vehicle);
		api.profile(second).andExpect(jsonPath("$.canSubmit").value(true));
		api.profile(third).andExpect(jsonPath("$.missing", contains("OWNER_AUTHORISATION")));
		String otherLetter = api.upload(third, "OWNER_AUTHORISATION", vehicle);
		assertThat(statusOf(letter)).isEqualTo("PENDING");

		for (Driver driver : List.of(second, third)) {
			api.as(driver, post("/v1/driver/application/submit"), "").andExpect(status().isOk());
			decide(driver, "start-review", "").andExpect(status().isOk());
		}
		api.approvePendingDocuments(second);
		assertThat(statusOf(otherLetter)).isEqualTo("PENDING");
		decide(second, "approve", "").andExpect(status().isOk())
			// The officer sees the shared documents too.
			.andExpect(jsonPath("$.documents[?(@.ownerType == 'VEHICLE')]", hasSize(5)));
		assertThat(api.capabilities(second)).isEqualTo(CAN_PUBLISH);
		decide(third, "approve", "").andExpect(status().isConflict());
		api.approvePendingDocuments(third);
		assertThat(statusOf(letter)).isEqualTo("APPROVED");
		decide(third, "approve", "").andExpect(status().isOk());

		// A letter that is gone stops one driver; a shared document that is gone stops everybody.
		decideDocument(otherLetter, "reject", REASON).andExpect(status().isOk());
		assertThat(api.capabilities(third)).isEmpty();
		assertThat(api.capabilities(second)).isEqualTo(CAN_PUBLISH);
		assertThat(api.capabilities(owner)).isEqualTo(CAN_PUBLISH);
		decideDocument(api.documentId(owner, "LIBRE"), "reject", REASON).andExpect(status().isOk());
		assertThat(api.capabilities(second)).isEmpty();
		assertThat(api.capabilities(owner)).isEmpty();
	}

	/** Has every driver document, and drives a vehicle that someone else registered. */
	private Driver linked(UUID vehicle) throws Exception {
		Driver driver = api.applicant();
		for (String type : DriverApi.DRIVER_DOCUMENTS) {
			api.upload(driver, type, null);
		}
		api.officer(post("/admin/v1/vehicles/" + vehicle + "/drivers"),
				"{\"driverId\":\"" + driver.id() + "\",\"reason\":\"Shares the car\"}")
			.andExpect(status().is2xxSuccessful());
		return driver;
	}

	private void changePlate(Driver driver, UUID vehicle) throws Exception {
		api.as(driver, patch("/v1/driver/vehicles/" + vehicle),
				"{\"plateNumber\":\"C%05d\"}".formatted(System.nanoTime() % 100_000))
			.andExpect(status().isOk());
	}

	private static List<String> documentStatuses(String json, String ownerType) {
		return JsonPath.read(json, "$.documents[?(@.ownerType == '" + ownerType + "')].document.status");
	}

	private void refuseAll(Driver driver, List<String> actions) throws Exception {
		for (String action : actions) {
			decide(driver, action, "{\"reason\":\"x\",\"note\":\"x\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_STATE"))
				.andExpect(jsonPath("$.detail").isNotEmpty());
		}
	}

	private ResultActions decide(Driver driver, String action, String json) throws Exception {
		return api.officer(post("/admin/v1/drivers/" + driver.id() + "/" + action), json);
	}

	private ResultActions decideDocument(String id, String action, String json) throws Exception {
		return api.officer(post("/admin/v1/documents/" + id + "/" + action), json);
	}

	private ResultActions approveVehicle(UUID id, int seats) throws Exception {
		return api.officer(post("/admin/v1/vehicles/" + id + "/approve"), "{\"passengerSeats\":" + seats + "}");
	}

	private void runDailyRound() throws Exception {
		beans.createBean(DocumentExpiryJob.class).execute(null);
	}

	private String statusOf(String documentId) {
		return (String) db.fetchValue("SELECT status FROM driver.verification_documents WHERE id = ?",
				UUID.fromString(documentId));
	}

	private long count(Class<?> type, Driver driver) {
		return events.received()
			.stream()
			.filter(type::isInstance)
			.filter(event -> event instanceof DocumentExpired expired ? expired.driverId().equals(driver.id())
					: event instanceof DocumentExpiring expiring && expiring.driverId().equals(driver.id()))
			.count();
	}

	private static void await(BooleanSupplier condition) throws InterruptedException {
		long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) {
				throw new AssertionError("condition not met within 10 s");
			}
			Thread.sleep(50);
		}
	}

}
