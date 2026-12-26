package com.condoride.api.notification;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.notification.application.MessageDelivery;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Code;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The inbox, the settings and push tokens over HTTP (API specification §2.1, §3.13). */
@IntegrationTest
class MessageApiTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	Notifier notifier;

	@Autowired
	MessageDelivery delivery;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	Scheduler scheduler;

	private record User(UUID id, String phone, String bearer) {
	}

	private User user(String language) {
		UUID id = UUID.randomUUID();
		String phone = "+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999);
		db.execute("INSERT INTO identity.users (id, phone_e164, preferred_language, time_display, calendar_display) "
				+ "VALUES (?, ?, ?, 'ETHIOPIAN', 'ETHIOPIAN')", id, phone, language);
		return new User(id, phone, "Bearer " + tokens.issueForUser(id, List.of("PASSENGER")).value());
	}

	private void notify(User user, NoticeType type, Target target) {
		tx.executeWithoutResult(status -> notifier.send(new Notice(type, user.id(),
				Map.of("from", new Name("Jemo 1", "ጀሞ 1"), "to", new Name("Bole", "ቦሌ"), "at",
						new At(Instant.parse("2026-12-28T04:30:00Z")), "count", new Count(2), "code", new Code("K7P2QX")),
				target, UUID.randomUUID().toString(), null, null)));
	}

	private ResultActions send(User user, MockHttpServletRequestBuilder request, String json) throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, user.bearer());
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	private String inbox(User user, String query) throws Exception {
		return send(user, get("/v1/me/messages" + query), null).andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
	}

	private ResultActions register(User user, String device, String members) throws Exception {
		return send(user, put("/v1/me/devices/" + device), "{\"platform\":\"ANDROID\"" + members + "}");
	}

	private String token(User user, String device) {
		return db.resultQuery("SELECT push_token FROM identity.user_devices WHERE user_id = ? AND device_id = ?", user.id(),
				device).fetchOne(0, String.class);
	}

	@Test
	void showsMessagesAsTheReaderReadsNow() throws Exception {
		User hana = user("en");
		UUID ride = UUID.randomUUID();
		notify(hana, NoticeType.BOOKING_CONFIRMED,
				new Target(TargetKind.RIDE, ride, Map.of("pickup", "a", "dropoff", "b", "seats", "2")));
		send(hana, get("/v1/me/messages"), null).andExpect(status().isOk())
			.andExpect(jsonPath("$.unread").value(1))
			.andExpect(jsonPath("$.nextCursor").doesNotExist())
			.andExpect(jsonPath("$.items[0].type").value("BOOKING_CONFIRMED"))
			.andExpect(jsonPath("$.items[0].category").value("BOOKING"))
			.andExpect(jsonPath("$.items[0].title").value("Your seat is booked"))
			.andExpect(jsonPath("$.items[0].body")
				.value("2 seats from Jemo 1 to Bole, Mon 19 Tahsas, 1:30 morning (07:30). Booking code K7P2QX."))
			.andExpect(jsonPath("$.items[0].target.kind").value("RIDE"))
			.andExpect(jsonPath("$.items[0].target.id").value(ride.toString()))
			.andExpect(jsonPath("$.items[0].target.query.seats").value("2"))
			.andExpect(jsonPath("$.items[0].read").value(false));

		send(hana, patch("/v1/me"),
				"{\"language\":\"am\",\"timeDisplay\":\"INTERNATIONAL\",\"calendarDisplay\":\"GREGORIAN\"}")
			.andExpect(status().isOk());
		assertThat(JsonPath.<String>read(inbox(hana, ""), "$.items[0].body"))
			.isEqualTo("ከጀሞ 1 ወደ ቦሌ፣ 2 ወንበሮች። ሰኞ ዲሴምበር 28፣ 07:30። የማስያዣ ኮድ፦ K7P2QX");
	}

	@Test
	void pagesNewestFirstAndMarksUpToAMessage() throws Exception {
		User hana = user("en");
		for (NoticeType type : List.of(NoticeType.BOOKING_CONFIRMED, NoticeType.RIDE_CANCELLED,
				NoticeType.JOIN_DECLINED)) {
			notify(hana, type, null);
		}
		String first = inbox(hana, "?limit=2");
		assertThat(JsonPath.<List<String>>read(first, "$.items[*].type")).containsExactly("JOIN_DECLINED",
				"RIDE_CANCELLED");
		assertThat(JsonPath.<Integer>read(first, "$.unread")).isEqualTo(3);
		String second = inbox(hana, "?limit=2&cursor=" + JsonPath.read(first, "$.nextCursor"));
		assertThat(JsonPath.<List<String>>read(second, "$.items[*].type")).containsExactly("BOOKING_CONFIRMED");
		assertThat(second).doesNotContain("nextCursor");

		send(hana, post("/v1/me/messages/read"), "{\"upTo\":\"" + JsonPath.read(first, "$.items[1].id") + "\"}")
			.andExpect(status().isNoContent());
		String after = inbox(hana, "");
		assertThat(JsonPath.<List<Boolean>>read(after, "$.items[*].read")).containsExactly(false, true, true);
		assertThat(JsonPath.<Integer>read(after, "$.unread")).isEqualTo(1);

		send(hana, get("/v1/me/messages?cursor=broken"), null).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		send(hana, post("/v1/me/messages/read"), "{}").andExpect(status().isBadRequest());
	}

	@Test
	void somebodyElsesMessagesDoNotExist() throws Exception {
		User hana = user("en");
		User abel = user("en");
		notify(hana, NoticeType.RIDE_CANCELLED, null);
		String id = JsonPath.read(inbox(hana, ""), "$.items[0].id");
		assertThat(JsonPath.<List<Object>>read(inbox(abel, ""), "$.items")).isEmpty();
		send(abel, post("/v1/me/messages/read"), "{\"upTo\":\"" + id + "\"}").andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		assertThat(JsonPath.<Integer>read(inbox(hana, ""), "$.unread")).isEqualTo(1);
		mvc.perform(get("/v1/me/messages")).andExpect(status().isUnauthorized());
	}

	@Test
	void settingsKeepWhatIsLeftOut() throws Exception {
		User hana = user("en");
		send(hana, get("/v1/me/message-settings"), null).andExpect(status().isOk())
			.andExpect(jsonPath("$.routeAlerts").value(true))
			.andExpect(jsonPath("$.reminders").value(true))
			.andExpect(jsonPath("$.news").value(false));
		send(hana, patch("/v1/me/message-settings"), "{\"routeAlerts\":false,\"news\":true}").andExpect(status().isOk());
		send(hana, patch("/v1/me/message-settings"), "{\"news\":false}").andExpect(status().isOk())
			.andExpect(jsonPath("$.routeAlerts").value(false))
			.andExpect(jsonPath("$.reminders").value(true))
			.andExpect(jsonPath("$.news").value(false));
	}

	@Test
	void aTokenBelongsToOneAccountAndDevice() throws Exception {
		User hana = user("en");
		User abel = user("en");
		String token = "ExponentPushToken[" + UUID.randomUUID() + "]";
		String device = "device-" + UUID.randomUUID();
		register(hana, device, ",\"pushToken\":\"" + token + "\"").andExpect(status().isNoContent());
		register(hana, device, ",\"appVersion\":\"1.0\"").andExpect(status().isNoContent());
		assertThat(token(hana, device)).as("kept when it is left out").isEqualTo(token);
		register(abel, device, ",\"pushToken\":\"" + token + "\"").andExpect(status().isNoContent());
		assertThat(token(hana, device)).isNull();
		assertThat(token(abel, device)).isEqualTo(token);
		register(abel, device + "-2", ",\"pushToken\":\"" + token + "\"").andExpect(status().isNoContent());
		assertThat(token(abel, device)).isNull();
		register(abel, device + "-2", ",\"pushToken\":\"\"").andExpect(status().isNoContent());
		assertThat(token(abel, device + "-2")).isNull();
	}

	@Test
	void developersReadPushesInTheInbox() throws Exception {
		User hana = user("en");
		register(hana, "device-" + UUID.randomUUID(), ",\"pushToken\":\"ExponentPushToken[" + UUID.randomUUID() + "]\"");
		notify(hana, NoticeType.RIDE_CANCELLED, null);
		delivery.run();
		mvc.perform(get("/dev/v1/push-inbox").param("phone", hana.phone()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].channelId").value("trips"))
			.andExpect(jsonPath("$[0].title").value("Your ride was cancelled"))
			.andExpect(jsonPath("$[0].data.type").value("RIDE_CANCELLED"));
	}

	/** A message belongs to the change it tells about, so it cannot be stored without a transaction. */
	@Test
	void aMessageNeedsATransaction() {
		Notice notice = new Notice(NoticeType.RIDE_CANCELLED, UUID.randomUUID(), Map.of(), null, "key", null, null);
		assertThatThrownBy(() -> notifier.send(notice)).isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	void theJobsAreScheduled() throws Exception {
		for (String job : List.of("message-delivery", "push-receipts", "message-purge")) {
			assertThat(scheduler.getTrigger(TriggerKey.triggerKey(job, "notification"))).as(job).isNotNull();
		}
	}

}
