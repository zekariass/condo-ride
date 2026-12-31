package com.condoride.api.driver;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import javax.imageio.ImageIO;

import com.condoride.api.IntegrationTest;
import com.condoride.api.Traces;
import com.condoride.api.driver.DriverApi.Driver;
import com.condoride.api.driver.application.DriverPhotoJob;
import com.condoride.api.identity.application.AccountClosures;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.driver.DriverApi.body;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The driver's photo as passengers see it (technical design §8.6). */
@IntegrationTest
class DriverPhotoTests {

	private static final String REASON = "{\"reason\":\"Not a face\"}";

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

	@Autowired
	AutowireCapableBeanFactory beans;

	private DriverApi api;

	private Driver passenger;

	@BeforeEach
	void setUp() {
		api = new DriverApi(mvc, db, tokens, storage);
		passenger = api.user();
	}

	@Test
	void anApprovedPhotoIsShownToSignedInPeopleOnly() throws Exception {
		Driver driver = withPhoto();
		String photo = photoOf(driver);
		byte[] picture = api.as(passenger, get("/v1/driver-photos/" + photo), "").andExpect(status().isOk())
			.andExpect(content().contentType("image/jpeg"))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=86400, private"))
			.andReturn().getResponse().getContentAsByteArray();
		assertThat(ImageIO.read(new ByteArrayInputStream(picture)).getWidth()).isEqualTo(256);
		mvc.perform(get("/v1/driver-photos/" + photo)).andExpect(status().isUnauthorized());
		// Neither the driver's id nor the document's leads to it.
		notFound(driver.id().toString());
		notFound(api.documentId(driver, "PHOTO"));
	}

	@Test
	void aPhotoIsNotShownBeforeTheDriverIsApprovedNorAfterwards() throws Exception {
		Driver driver = api.readyForApproval();
		await(() -> rows(driver) == 1);
		db.execute("UPDATE driver.driver_photos SET image = '\\xffd8ff'::bytea WHERE driver_id = ?", driver.id());
		api.profile(driver).andExpect(jsonPath("$.photoId").doesNotExist());
		String made = db.fetchValue("SELECT photo_id FROM driver.driver_photos WHERE driver_id = ?", driver.id()).toString();
		notFound(made);
		decide(driver, "approve", "");
		assertThat(photoOf(driver)).isEqualTo(made);
		decide(driver, "suspend", REASON);
		api.profile(driver).andExpect(jsonPath("$.photoId").doesNotExist());
		notFound(made);
		decide(driver, "reinstate", "");
		assertThat(photoOf(driver)).isEqualTo(made);
	}

	@Test
	void aNewPhotoTakesThePlaceOfTheOldOneOnceItIsApproved() throws Exception {
		Driver driver = withPhoto();
		String old = photoOf(driver);
		String waiting = upload(driver, photo());
		assertThat(photoOf(driver)).isEqualTo(old);
		api.officer(post("/admin/v1/documents/" + waiting + "/reject"), REASON).andExpect(status().isOk());
		assertThat(photoOf(driver)).isEqualTo(old);
		approvedPhoto(driver);
		assertThat(photoOf(driver)).isNotEqualTo(old);
		notFound(old);
		// An approval taken back.
		String shown = photoOf(driver);
		api.officer(post("/admin/v1/documents/" + api.documentId(driver, "PHOTO") + "/reject"), REASON)
			.andExpect(status().isOk());
		notFound(shown);
	}

	@Test
	void theHourlyRoundMakesWhatIsMissing() throws Exception {
		Driver driver = withPhoto();
		db.execute("DELETE FROM driver.driver_photos WHERE driver_id = ?", driver.id());
		api.profile(driver).andExpect(jsonPath("$.photoId").doesNotExist());
		beans.createBean(DriverPhotoJob.class).execute(null);
		assertThat(photoOf(driver)).isNotNull();
	}

	@Test
	void aFileWithoutAPictureLeavesTheFirstLetter() throws Exception {
		Driver driver = api.approved();
		await(() -> rows(driver) == 1);
		api.profile(driver).andExpect(status().isOk()).andExpect(jsonPath("$.photoId").doesNotExist());
		beans.createBean(DriverPhotoJob.class).execute(null);
		assertThat(db.fetchValue("SELECT image IS NULL FROM driver.driver_photos WHERE driver_id = ?", driver.id()))
			.isEqualTo(true);
	}

	@Test
	void thePictureGoesWithTheAccount() throws Exception {
		Driver driver = withPhoto();
		String photo = photoOf(driver);
		api.as(driver, post("/v1/me/deletion-request"), "").andExpect(status().isOk());
		Traces.due(db, driver.id());
		closures.eraseDue();
		assertThat(rows(driver)).isZero();
		notFound(photo);
		// The papers stay for the authority; the job does not make a picture of them again.
		beans.createBean(DriverPhotoJob.class).execute(null);
		assertThat(rows(driver)).isZero();
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private Driver withPhoto() throws Exception {
		Driver driver = api.approved();
		await(() -> rows(driver) == 1);
		approvedPhoto(driver);
		return driver;
	}

	/** Uploads a photo, approves it and waits for its picture. */
	private void approvedPhoto(Driver driver) throws Exception {
		String document = upload(driver, photo());
		api.officer(post("/admin/v1/documents/" + document + "/approve"), "").andExpect(status().isOk());
		await(() -> db.fetchExists(db.selectOne().from("driver.driver_photos").where("document_id = ?::uuid", document)));
	}

	private String upload(Driver driver, byte[] content) throws Exception {
		String document = api.startUpload(driver, """
				{"type":"PHOTO","contentType":"image/jpeg","sizeBytes":%d}""".formatted(content.length), content);
		api.submitDocument(driver, document).andExpect(status().isOk());
		return document;
	}

	private static byte[] photo() throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(600, 800, BufferedImage.TYPE_INT_RGB), "jpg", bytes);
		return bytes.toByteArray();
	}

	private String photoOf(Driver driver) throws Exception {
		return JsonPath.read(body(api.profile(driver).andExpect(status().isOk())), "$.photoId");
	}

	private void notFound(String photo) throws Exception {
		String answer = body(api.as(passenger, get("/v1/driver-photos/" + UUID.fromString(photo)), "")
			.andExpect(status().isNotFound()));
		assertThat(answer.getBytes(StandardCharsets.UTF_8)).isNotEmpty();
		assertThat((String) JsonPath.read(answer, "$.code")).isEqualTo("NOT_FOUND");
	}

	private void decide(Driver driver, String action, String json) throws Exception {
		api.officer(post("/admin/v1/drivers/" + driver.id() + "/" + action), json).andExpect(status().isOk());
	}

	private int rows(Driver driver) {
		return ((Number) db.fetchValue("SELECT count(*) FROM driver.driver_photos WHERE driver_id = ?", driver.id())).intValue();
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
