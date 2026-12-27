package com.condoride.api.driver;

import java.util.List;

import com.condoride.api.IntegrationTest;
import com.condoride.api.Traces;
import com.condoride.api.driver.DriverApi.Driver;
import com.condoride.api.identity.application.AccountClosures;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.driver.DriverApi.body;
import static com.condoride.api.driver.DriverApi.document;
import static com.condoride.api.driver.DriverApi.uniqueNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What stays of somebody who drove, and that nothing stays of somebody who only applied (technical design §20.3). */
@IntegrationTest
class LeavingDriverTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	InMemoryObjectStorage storage;

	@Autowired
	AccountClosures closures;

	private DriverApi api;

	@BeforeEach
	void setUp() {
		api = new DriverApi(mvc, db, tokens, storage);
	}

	@Test
	void anApplicantTakesEverythingAlong() throws Exception {
		Driver driver = api.submitted();
		List<String> files = files(driver);
		assertThat(files).hasSizeGreaterThanOrEqualTo(8).anyMatch(storage::contains);

		erased(driver);
		assertThat(files).noneMatch(storage::contains);
		assertThat(count("driver.verification_documents WHERE uploaded_by = '" + driver.id() + "'")).isZero();
		assertThat(count("fleet.vehicles WHERE registered_by = '" + driver.id() + "'")).isZero();
		assertThat(profile(driver)).isEqualTo("DEACTIVATED, no name, no licence");
		assertThat(Traces.of(db, driver.phone())).isEmpty();
		api.officer(get("/admin/v1/drivers/" + driver.id()), "").andExpect(status().isOk())
			.andExpect(jsonPath("$.phoneMasked").value("account deleted"));
	}

	@Test
	void thePapersOfADriverStayForTheAuthority() throws Exception {
		Driver driver = api.approved();
		List<String> files = files(driver);
		erased(driver);
		assertThat(files).anyMatch(storage::contains);
		assertThat(count("driver.verification_documents WHERE uploaded_by = '" + driver.id() + "'")).isEqualTo(8);
		assertThat(profile(driver)).isEqualTo("DEACTIVATED, a name, a licence");
		assertThat(db.fetchValue("SELECT status FROM fleet.vehicles WHERE registered_by = ?", driver.id()))
			.isEqualTo("RETIRED");
		assertThat(db.fetchValue("SELECT status FROM fleet.driver_vehicle_authorisations WHERE driver_id = ?",
				driver.id())).isEqualTo("REVOKED");
		api.officer(get("/admin/v1/drivers/" + driver.id()), "").andExpect(status().isOk());
	}

	@Test
	void theCopySaysWhatWeKnowAboutTheDriverWithoutWholeNumbers() throws Exception {
		Driver driver = api.approved();
		db.execute("UPDATE identity.users SET preferred_language = 'en' WHERE id = ?", driver.id());
		String number = uniqueNumber();
		api.upload(driver, document("NATIONAL_ID", null, number, null));
		String copy = body(api.as(driver, post("/v1/me/data-export"), "").andExpect(status().isOk()));
		assertThat(copy).contains("<h2>Driver profile</h2>", "Licensed ride-hailing car", "Approved", "Bolo (annual inspection)",
				"Toyota", "<td>White</td>", "<td>Owner</td>", number.substring(number.length() - 4))
			.doesNotContain(number, "uploads/", "null");
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private void erased(Driver driver) throws Exception {
		api.as(driver, post("/v1/me/deletion-request"), "").andExpect(status().isOk());
		Traces.due(db, driver.id());
		closures.eraseDue();
		assertThat(db.fetchValue("SELECT status FROM identity.users WHERE id = ?", driver.id())).isEqualTo("PSEUDONYMISED");
	}

	private List<String> files(Driver driver) {
		return db.fetch("SELECT unnest(ARRAY[upload_key, storage_key]) FROM driver.verification_documents "
				+ "WHERE uploaded_by = ?", driver.id()).getValues(0, String.class).stream().filter(key -> key != null).toList();
	}

	private int count(String from) {
		return ((Number) db.fetchValue("SELECT count(*) FROM " + from)).intValue();
	}

	private String profile(Driver driver) {
		return db.fetchValue("SELECT verification_status || CASE WHEN first_name IS NULL THEN ', no name' ELSE ', a name' END "
				+ "|| CASE WHEN licence_number_hash IS NULL THEN ', no licence' ELSE ', a licence' END "
				+ "FROM driver.driver_profiles WHERE user_id = ?", driver.id()).toString();
	}

}
