package com.condoride.api.driver;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.StaffTokens;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import com.condoride.api.platform.time.TimeConfig;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Drives the whole onboarding over HTTP: as drivers, and as staff. */
final class DriverApi {

	static final List<String> DRIVER_DOCUMENTS = List.of("PHOTO", "NATIONAL_ID", "DRIVING_LICENCE", "OPERATING_LICENCE");

	static final List<String> VEHICLE_DOCUMENTS = List.of("LIBRE", "BOLO_INSPECTION", "THIRD_PARTY_INSURANCE",
			"VEHICLE_PHOTO");

	private static final List<String> WITH_EXPIRY = List.of("DRIVING_LICENCE", "OPERATING_LICENCE", "BOLO_INSPECTION",
			"THIRD_PARTY_INSURANCE", "OWNER_AUTHORISATION");

	private static final List<String> WITH_NUMBER = List.of("NATIONAL_ID", "DRIVING_LICENCE");

	final MockMvc mvc;

	final DSLContext db;

	final AccessTokens tokens;

	final InMemoryObjectStorage storage;

	final StaffTokens.Staff officer;

	DriverApi(MockMvc mvc, DSLContext db, AccessTokens tokens, InMemoryObjectStorage storage) {
		this.mvc = mvc;
		this.db = db;
		this.tokens = tokens;
		this.storage = storage;
		this.officer = staff("VERIFICATION_OFFICER");
	}

	record Driver(UUID id, String phone, String bearer) {
	}

	/** An account that has not applied. */
	Driver user() {
		UUID id = UUID.randomUUID();
		String phone = "+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999);
		db.execute("INSERT INTO identity.users (id, phone_e164, first_name, last_name) VALUES (?, ?, 'Hana', 'Bekele')", id,
				phone);
		db.execute("INSERT INTO identity.user_roles (user_id, role) VALUES (?, 'PASSENGER')", id);
		return new Driver(id, phone, "Bearer " + tokens.issueForUser(id, List.of("PASSENGER")).value());
	}

	Driver applicant() throws Exception {
		Driver driver = user();
		as(driver, post("/v1/driver/application"), "{\"operatorType\":\"LICENSED_RIDE_HAILING_CAR\"}")
			.andExpect(status().isCreated());
		as(driver, patch("/v1/driver/profile"), "{\"licenceGrade\":\"3\"}").andExpect(status().isOk());
		return driver;
	}

	/** Submitted with every document and one vehicle. */
	Driver submitted() throws Exception {
		Driver driver = applicant();
		UUID vehicle = vehicle(driver, "CAR", "OWNER");
		for (String type : DRIVER_DOCUMENTS) {
			upload(driver, type, null);
		}
		for (String type : VEHICLE_DOCUMENTS) {
			upload(driver, type, vehicle);
		}
		as(driver, post("/v1/driver/application/submit"), "").andExpect(status().isOk());
		return driver;
	}

	/** Approved documents and vehicle; the driver decision is still open. */
	Driver readyForApproval() throws Exception {
		Driver driver = submitted();
		officer(post("/admin/v1/drivers/" + driver.id() + "/start-review"), "").andExpect(status().isOk());
		approvePendingDocuments(driver);
		officer(post("/admin/v1/vehicles/" + firstVehicle(driver) + "/approve"), "{\"passengerSeats\":4}")
			.andExpect(status().isOk());
		return driver;
	}

	Driver approved() throws Exception {
		Driver driver = readyForApproval();
		officer(post("/admin/v1/drivers/" + driver.id() + "/approve"), "").andExpect(status().isOk());
		return driver;
	}

	void approvePendingDocuments(Driver driver) throws Exception {
		List<String> ids = JsonPath.read(detail(driver), "$.documents[?(@.document.status == 'PENDING')].document.id");
		for (String id : ids) {
			officer(post("/admin/v1/documents/" + id + "/approve"), "").andExpect(status().isOk());
		}
	}

	UUID vehicle(Driver driver, String category, String relation) throws Exception {
		String body = body(as(driver, post("/v1/driver/vehicles"), """
				{"categoryCode":"%s","plateCode":"3","plateRegion":"AA","plateNumber":"B%05d","make":"Toyota",
				 "model":"Corolla","colourEn":"White","colourAm":"ነጭ","modelYear":2018,"relation":"%s"}"""
			.formatted(category, ThreadLocalRandom.current().nextInt(100_000), relation)).andExpect(status().isCreated()));
		return UUID.fromString(JsonPath.read(body, "$.id"));
	}

	static String uniqueNumber() {
		return "ET" + Math.abs(ThreadLocalRandom.current().nextLong());
	}

	static LocalDate today() {
		return LocalDate.now(TimeConfig.ADDIS_ABABA);
	}

	static byte[] jpeg(int size) {
		byte[] content = new byte[size];
		content[0] = (byte) 0xFF;
		content[1] = (byte) 0xD8;
		content[2] = (byte) 0xFF;
		return content;
	}

	/** A valid request body for this type, valid for a year. */
	static String document(String type, UUID vehicleId, String number, LocalDate expiresOn) {
		return """
				{"type":"%s","contentType":"image/jpeg","sizeBytes":2048%s%s%s}""".formatted(type,
				vehicleId == null ? "" : ",\"vehicleId\":\"" + vehicleId + "\"",
				number == null ? "" : ",\"documentNumber\":\"" + number + "\"",
				expiresOn == null ? "" : ",\"expiresOn\":\"" + expiresOn + "\"");
	}

	static String document(String type, UUID vehicleId) {
		return document(type, vehicleId, WITH_NUMBER.contains(type) ? uniqueNumber() : null,
				WITH_EXPIRY.contains(type) ? today().plusYears(1) : null);
	}

	/** Uploads and submits a good file; returns the document id. */
	String upload(Driver driver, String type, UUID vehicleId) throws Exception {
		return upload(driver, document(type, vehicleId));
	}

	String upload(Driver driver, String documentJson) throws Exception {
		String id = startUpload(driver, documentJson, jpeg(2048));
		submitDocument(driver, id).andExpect(status().isOk());
		return id;
	}

	/** Announces the document and stores {@code content} at the URL, without submitting. */
	String startUpload(Driver driver, String documentJson, byte[] content) throws Exception {
		String body = body(as(driver, post("/v1/driver/documents"), documentJson).andExpect(status().isCreated()));
		storage.put(JsonPath.read(body, "$.upload.url"), Arrays.copyOf(content, content.length));
		return JsonPath.read(body, "$.documentId");
	}

	ResultActions submitDocument(Driver driver, String documentId) throws Exception {
		return as(driver, post("/v1/driver/documents/" + documentId + "/submit"), "");
	}

	String documentId(Driver driver, String type) throws Exception {
		List<String> ids = JsonPath.read(detail(driver), "$.documents[?(@.type == '" + type + "')].document.id");
		return ids.getFirst();
	}

	UUID firstVehicle(Driver driver) throws Exception {
		return UUID.fromString(JsonPath.read(detail(driver), "$.vehicles[0].id"));
	}

	String detail(Driver driver) throws Exception {
		return body(officer(get("/admin/v1/drivers/" + driver.id()), "").andExpect(status().isOk()));
	}

	/** Moves the approved document of this type to another expiry date, as if time had passed. */
	void setExpiry(Driver driver, String type, LocalDate expiresOn) {
		db.execute("UPDATE driver.verification_documents SET expires_on = ?::date WHERE uploaded_by = ? "
				+ "AND document_type = ? AND status = 'APPROVED'", expiresOn.toString(), driver.id(), type);
	}

	List<String> capabilities(Driver driver) throws Exception {
		return JsonPath.read(body(as(driver, get("/v1/me"), "").andExpect(status().isOk())), "$.capabilities");
	}

	ResultActions profile(Driver driver) throws Exception {
		return as(driver, get("/v1/driver/profile"), "");
	}

	ResultActions as(Driver driver, MockHttpServletRequestBuilder request, String json) throws Exception {
		return send(driver.bearer(), request, json);
	}

	ResultActions officer(MockHttpServletRequestBuilder request, String json) throws Exception {
		return send(officer.bearer(), request, json);
	}

	StaffTokens.Staff staff(String... roles) {
		return new StaffTokens(db, tokens).staff(roles);
	}

	ResultActions send(String bearer, MockHttpServletRequestBuilder request, String json) throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, bearer);
		if (!json.isEmpty()) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
	}

}
