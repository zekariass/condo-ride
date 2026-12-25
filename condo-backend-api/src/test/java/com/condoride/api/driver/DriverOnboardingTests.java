package com.condoride.api.driver;

import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.driver.DriverApi.Driver;
import com.condoride.api.fleet.application.VehicleCategories;
import com.condoride.api.fleet.application.VehicleCategories.VehicleCategory;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.driver.DriverApi.document;
import static com.condoride.api.driver.DriverApi.jpeg;
import static com.condoride.api.driver.DriverApi.today;
import static com.condoride.api.driver.DriverApi.uniqueNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The driver's side: application, uploads and what is refused (API specification §2.5). */
@IntegrationTest
class DriverOnboardingTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	InMemoryObjectStorage storage;

	@Autowired
	VehicleCategories categories;

	DriverApi api;

	@BeforeEach
	void setUp() {
		api = new DriverApi(mvc, db, tokens, storage);
	}

	@Test
	void onlyEnabledOperatorTypesAreOfferedAndTheirCategoriesExist() throws Exception {
		String body = DriverApi.body(api.as(api.user(), get("/v1/driver/operator-types"), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].code", contains("LICENSED_RIDE_HAILING_CAR", "CONTRACT_MINIBUS")))
			.andExpect(jsonPath("$[0].requiredDocuments", hasSize(9)))
			.andExpect(jsonPath("$[0].requiredDocuments[2].type").value("DRIVING_LICENCE"))
			.andExpect(jsonPath("$[0].requiredDocuments[2].ownerType").value("DRIVER"))
			.andExpect(jsonPath("$[0].requiredDocuments[2].expiryRequired").value(true))
			.andExpect(jsonPath("$[0].requiredDocuments[2].numberRequired").value(true)));
		List<String> used = JsonPath.read(body, "$[*].vehicleCategories[*]");
		assertThat(categories.active()).extracting(VehicleCategory::code).containsAll(used);
	}

	@Test
	void anApplicationStartsOnceWithTheAccountNameAndListsWhatIsMissing() throws Exception {
		Driver driver = api.user();
		api.profile(driver).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
		for (String type : List.of("PRIVATE_CAR", "SPACESHIP")) {
			api.as(driver, post("/v1/driver/application"), "{\"operatorType\":\"" + type + "\"}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("operatorType"));
		}
		String apply = "{\"operatorType\":\"LICENSED_RIDE_HAILING_CAR\"}";
		api.as(driver, post("/v1/driver/application"), apply)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("APPLICANT"))
			.andExpect(jsonPath("$.firstName").value("Hana"))
			.andExpect(jsonPath("$.canSubmit").value(false))
			.andExpect(jsonPath("$.missing", contains("licenceGrade", "PHOTO", "NATIONAL_ID", "DRIVING_LICENCE",
					"OPERATING_LICENCE", "vehicle")))
			.andExpect(jsonPath("$.documents", hasSize(4)))
			.andExpect(jsonPath("$.documents[0].document").doesNotExist())
			.andExpect(jsonPath("$.capabilities", hasSize(0)));
		api.as(driver, post("/v1/driver/application"), apply)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		api.as(driver, post("/v1/driver/application/submit"), "")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").isNotEmpty());
	}

	@Test
	void profileDetailsAreCheckedAndFrozenAfterSubmission() throws Exception {
		Driver driver = api.applicant();
		api.as(driver, patch("/v1/driver/profile"), "{\"firstName\":\" ሃና \",\"licenceGrade\":\"ሕዝብ 1\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.firstName").value("ሃና"))
			.andExpect(jsonPath("$.lastName").value("Bekele"));
		api.as(driver, patch("/v1/driver/profile"), "{\"firstName\":\"  \"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("firstName"));
		api.as(driver, patch("/v1/driver/profile"), "{\"licenceGrade\":\"<b>\"}")
			.andExpect(jsonPath("$.errors[0].field").value("licenceGrade"));

		Driver submitted = api.submitted();
		api.as(submitted, patch("/v1/driver/profile"), "{\"licenceGrade\":\"4\"}").andExpect(status().isConflict());
		api.as(submitted, post("/v1/driver/documents"), document("PHOTO", null)).andExpect(status().isConflict());
		api.as(submitted, post("/v1/driver/application/submit"), "").andExpect(status().isConflict());
	}

	@Test
	void uploadedDocumentsFillTheChecklistAndNeverShowTheNumber() throws Exception {
		Driver driver = api.applicant();
		String number = uniqueNumber();
		String id = api.startUpload(driver, document("DRIVING_LICENCE", null, number, today().plusYears(2)), jpeg(2048));
		api.profile(driver)
			.andExpect(jsonPath("$.documents[2].document.status").value("AWAITING_UPLOAD"))
			.andExpect(jsonPath("$.missing", hasItem("DRIVING_LICENCE")));
		api.submitDocument(driver, id)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.uploadedAt").isNotEmpty())
			.andExpect(content().string(not(containsString(number))));
		// A repeated call after a lost response changes nothing.
		api.submitDocument(driver, id).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
		api.profile(driver)
			.andExpect(jsonPath("$.missing", not(hasItem("DRIVING_LICENCE"))))
			.andExpect(content().string(not(containsString(number))));

		assertThat(db.fetchValue("SELECT document_number_enc FROM driver.verification_documents WHERE id = ?",
				UUID.fromString(id))).isInstanceOfSatisfying(byte[].class,
						stored -> assertThat(new String(stored, java.nio.charset.StandardCharsets.ISO_8859_1))
							.doesNotContain(number));

		// A new upload replaces the waiting one.
		String second = api.upload(driver, "DRIVING_LICENCE", null);
		api.profile(driver).andExpect(jsonPath("$.documents[2].document.id").value(second));
		assertThat(statusOf(id)).isEqualTo("SUPERSEDED");
		api.submitDocument(driver, id).andExpect(status().isConflict());
	}

	@Test
	void documentMetadataIsValidated() throws Exception {
		Driver driver = api.applicant();
		UUID vehicle = api.vehicle(driver, "CAR", "OWNER");
		refused(driver, document("DRIVING_LICENCE", null, null, null), "documentNumber", "expiresOn");
		refused(driver, document("DRIVING_LICENCE", null, "12", today().minusDays(1)), "documentNumber", "expiresOn");
		refused(driver, document("PHOTO", vehicle), "vehicleId");
		refused(driver, document("LIBRE", null), "vehicleId");
		refused(driver, document("PHOTO", null).replace("image/jpeg", "image/svg+xml"), "contentType");
		refused(driver, document("PHOTO", null).replace("2048", "10485761"), "sizeBytes");
		refused(driver, document("PHOTO", null).replace("2048", "0"), "sizeBytes");
		refused(driver, document("LIBRE", api.vehicle(driver, "MINIBUS", "OWNER")), "vehicleId");
		// Valid through today is still valid.
		api.as(driver, post("/v1/driver/documents"), document("DRIVING_LICENCE", null, uniqueNumber(), today()))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.upload.method").value("PUT"))
			.andExpect(jsonPath("$.upload.headers['Content-Type']").value("image/jpeg"))
			.andExpect(jsonPath("$.upload.expiresAt").isNotEmpty())
			.andExpect(content().string(not(containsString(driver.id().toString()))));
	}

	@Test
	void theFileItselfIsChecked() throws Exception {
		Driver driver = api.applicant();
		String missing = JsonPath.read(DriverApi.body(api.as(driver, post("/v1/driver/documents"), document("PHOTO", null))),
				"$.documentId");
		api.submitDocument(driver, missing)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value(containsString("not been uploaded")));

		byte[] html = java.util.Arrays.copyOf("<html><script>".getBytes(), 2048);
		String fake = api.startUpload(driver, document("PHOTO", null), html);
		int objects = storage.size();
		api.submitDocument(driver, fake)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("contentType"));
		assertThat(storage.size()).isEqualTo(objects);
		assertThat(statusOf(fake)).isEqualTo("AWAITING_UPLOAD");

		// A real JPEG declared as PDF is refused too.
		String mislabelled = api.startUpload(driver, document("PHOTO", null).replace("image/jpeg", "application/pdf"),
				jpeg(2048));
		api.submitDocument(driver, mislabelled).andExpect(jsonPath("$.errors[0].field").value("contentType"));

		String oversize = api.startUpload(driver, document("PHOTO", null), jpeg(10 * 1024 * 1024 + 1));
		api.submitDocument(driver, oversize)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("sizeBytes"));
		String otherSize = api.startUpload(driver, document("PHOTO", null), jpeg(3000));
		api.submitDocument(driver, otherSize).andExpect(jsonPath("$.errors[0].field").value("sizeBytes"));
	}

	@Test
	void theFileCannotBeSwappedAfterSubmission() throws Exception {
		Driver driver = api.applicant();
		String body = DriverApi.body(api.as(driver, post("/v1/driver/documents"), document("PHOTO", null)));
		String url = JsonPath.read(body, "$.upload.url");
		UUID id = UUID.fromString(JsonPath.read(body, "$.documentId"));
		storage.put(url, jpeg(2048));
		api.submitDocument(driver, id.toString()).andExpect(status().isOk());
		String kept = (String) db.fetchValue("SELECT storage_key FROM driver.verification_documents WHERE id = ?", id);
		storage.put(url, new byte[2048]);
		assertThat(url).doesNotContain(kept);
		assertThat(storage.firstBytes(kept, 3)).isEqualTo(new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF });
	}

	@Test
	void anotherDriversDocumentsAndVehiclesAreOutOfReach() throws Exception {
		Driver owner = api.applicant();
		Driver other = api.applicant();
		UUID vehicle = api.vehicle(owner, "CAR", "OWNER");
		String document = api.startUpload(owner, document("PHOTO", null), jpeg(2048));
		api.submitDocument(other, document).andExpect(status().isNotFound());
		refused(other, document("LIBRE", vehicle), "vehicleId");
		// The same answer as for a vehicle that does not exist.
		refused(other, document("LIBRE", UUID.randomUUID()), "vehicleId");
		api.submitDocument(owner, document).andExpect(status().isOk());
	}

	@Test
	void aLicenceOrIdBelongsToOneDriver() throws Exception {
		Driver first = api.applicant();
		Driver second = api.applicant();
		String number = uniqueNumber();
		api.upload(first, document("NATIONAL_ID", null, number, null));
		String disguised = number.substring(0, 5).toLowerCase() + " - " + number.substring(5);
		String body = DriverApi.body(refused(second, document("NATIONAL_ID", null, disguised, null), "documentNumber"));
		assertThat(body).doesNotContain(first.id().toString()).doesNotContain(number).doesNotContain("Hana");
		// The same digits as a licence number are something else.
		api.upload(second, document("DRIVING_LICENCE", null, number, today().plusYears(1)));
		// The holder can upload it again.
		api.upload(first, document("NATIONAL_ID", null, number, null));
	}

	@Test
	void aNumberAnnouncedByTwoDriversGoesToTheFirstSubmission() throws Exception {
		Driver first = api.applicant();
		Driver second = api.applicant();
		String number = uniqueNumber();
		String a = api.startUpload(first, document("NATIONAL_ID", null, number, null), jpeg(2048));
		String b = api.startUpload(second, document("NATIONAL_ID", null, number, null), jpeg(2048));
		List<Integer> results = Race.run(() -> api.submitDocument(first, a), () -> api.submitDocument(second, b));
		assertThat(results).containsExactlyInAnyOrder(200, 400);
	}

	@Test
	void ownersNeedNoAuthorisationButOtherDriversDo() throws Exception {
		Driver driver = api.applicant();
		UUID borrowed = api.vehicle(driver, "CAR", "AUTHORISED_DRIVER");
		for (String type : DriverApi.VEHICLE_DOCUMENTS) {
			api.upload(driver, type, borrowed);
		}
		api.profile(driver)
			.andExpect(jsonPath("$.missing", hasItem("OWNER_AUTHORISATION")))
			.andExpect(jsonPath("$.documents[?(@.type == 'OWNER_AUTHORISATION')].required", contains(true)));
		api.upload(driver, "OWNER_AUTHORISATION", borrowed);
		for (String type : DriverApi.DRIVER_DOCUMENTS) {
			api.upload(driver, type, null);
		}
		// A second, unfinished vehicle does not hold the application up.
		api.vehicle(driver, "CAR", "OWNER");
		api.profile(driver).andExpect(jsonPath("$.missing", hasSize(0))).andExpect(jsonPath("$.canSubmit").value(true));
		api.as(driver, post("/v1/driver/application/submit"), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("SUBMITTED"))
			.andExpect(jsonPath("$.submittedAt").isNotEmpty())
			.andExpect(jsonPath("$.canSubmit").value(false));
	}

	@Test
	void uploadsAreRateLimited() throws Exception {
		Driver driver = api.applicant();
		for (int i = 0; i < 60; i++) {
			api.as(driver, post("/v1/driver/documents"), document("PHOTO", null)).andExpect(status().isCreated());
		}
		api.as(driver, post("/v1/driver/documents"), document("PHOTO", null)).andExpect(status().isTooManyRequests());
	}

	private org.springframework.test.web.servlet.ResultActions refused(Driver driver, String json, String... fields)
			throws Exception {
		return api.as(driver, post("/v1/driver/documents"), json)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder(fields)));
	}

	private String statusOf(String documentId) {
		return (String) db.fetchValue("SELECT status FROM driver.verification_documents WHERE id = ?",
				UUID.fromString(documentId));
	}

}
