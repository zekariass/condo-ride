package com.condoride.api.notification.application;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.notification.application.Notice.Amount;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Code;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.Notice.Word;
import com.condoride.api.notification.application.NoticeTexts.Part;
import com.condoride.api.notification.application.Recipients.Recipient;
import com.condoride.api.platform.money.Money;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Every message has every text in both languages: a missing one fails here, not at a user. */
class NoticeTextsTest {

	private static final Properties EN = bundle("messages.properties");

	private static final Properties AM = bundle("messages_am.properties");

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{[^}]*}");

	/** What the modules send, and for ROUTE_ALERT_MATCHED what the demand module agreed to send. */
	private static final Map<String, Param> PARAMS = Map.of("name",
			new Name("Weekly commuter", "የሳምንቱ ተጓዥ"), "from", new Name("Jemo 1", "ጀሞ 1"), "to",
			new Name("Megenagna", "መገናኛ"), "at", new At(Instant.parse("2026-12-28T04:30:00Z")), "count", new Count(2),
			"code", new Code("K7P2QX"), "amount", new Amount(Money.birr(1000)), "document", new Word("LIBRE"), "reason",
			new Word("NOT_STARTED"));

	private final NoticeTexts texts = new NoticeTexts(messages());

	static ResourceBundleMessageSource messages() {
		ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
		messages.setBasename("messages");
		messages.setDefaultEncoding("UTF-8");
		messages.setFallbackToSystemLocale(false);
		return messages;
	}

	static Recipient reader(String language, boolean ethiopian) {
		return new Recipient(UUID.randomUUID(), "+251911234567", language, ethiopian, ethiopian, List.of());
	}

	@Test
	void everyTypeHasEveryTextInBothLanguages() {
		for (NoticeType type : NoticeType.values()) {
			for (Part part : Part.values()) {
				String key = "notify." + type + "." + part.name().toLowerCase();
				boolean expected = part != Part.SMS || type.smsFallback();
				assertThat(EN.containsKey(key)).as("English " + key).isEqualTo(expected);
				assertThat(AM.containsKey(key)).as("Amharic " + key).isEqualTo(expected);
			}
		}
		assertThat(keys(AM)).isEqualTo(keys(EN));
		for (DocumentType type : DocumentType.values()) {
			assertThat(EN).containsKey("notify.word." + type);
		}
		assertThat(EN).containsKeys("notify.word.MINIMUM_NOT_REACHED", "notify.word.NOT_STARTED");
	}

	@Test
	void allParametersAreKnownAndNoneIsLeftInTheText() {
		for (String key : keys(EN)) {
			for (Properties bundle : List.of(EN, AM)) {
				PLACEHOLDER.matcher(bundle.getProperty(key))
					.results()
					.forEach(found -> assertThat(PARAMS).as(key)
						.containsKey(found.group().substring(1, found.group().length() - 1)));
			}
		}
		for (NoticeType type : NoticeType.values()) {
			for (Recipient reader : List.of(reader("en", false), reader("am", true))) {
				assertThat(texts.render(type, Part.BODY, PARAMS, reader)).isNotBlank().doesNotContain("{", "  ");
			}
		}
	}

	/** They pass through Google and Apple, and show on a locked screen. */
	@Test
	void whatAPushSaysIsGeneral() {
		keys(EN).stream().filter(key -> key.contains(".title") || key.contains(".push")).forEach(key -> {
			assertThat(EN.getProperty(key)).as(key).doesNotContain("{");
			assertThat(AM.getProperty(key)).as(key).doesNotContain("{");
		});
	}

	/** A passenger must not learn that a driver was suspended or owes commission. */
	@Test
	void passengersAreNotToldAboutTheDriver() {
		keys(EN).stream()
			.filter(key -> Stream.of("RIDE_CANCELLED.", "RIDE_NOT_OPERATED.").anyMatch(key::contains))
			.forEach(key -> assertThat(EN.getProperty(key).toLowerCase()).doesNotContain("driver", "suspend", "commission",
					"{reason}"));
	}

	@Test
	void writesInTheLanguageAndTimeDisplayOfTheReader() {
		assertThat(texts.render(NoticeType.BOOKING_CONFIRMED, Part.BODY, PARAMS, reader("en", false)))
			.isEqualTo("2 seats from Jemo 1 to Megenagna, Mon 28 Dec, 07:30. Booking code K7P2QX.");
		assertThat(texts.render(NoticeType.BOOKING_CONFIRMED, Part.SMS, PARAMS, reader("am", true)))
			.isEqualTo("Condo Ride፦ ወንበርዎ ተይዟል። ጀሞ 1፣ ሰኞ ታኅሣሥ 19፣ ጠዋት 1:30 (07:30)። ኮድ K7P2QX");
		assertThat(texts.render(NoticeType.CASH_PAUSED, Part.BODY, PARAMS, reader("en", false))).contains("ETB 1,000.");
		assertThat(texts.render(NoticeType.CASH_PAUSED, Part.BODY, PARAMS, reader("am", true))).contains("1,000 ብር");
	}

	@Test
	void countsOneAndNoneDifferently() {
		Map<String, Param> one = with(1);
		assertThat(texts.render(NoticeType.ROUTE_ALERT_MATCHED, Part.PUSH, one, reader("en", false)))
			.isEqualTo("A ride for your alert is available.");
		assertThat(texts.render(NoticeType.ROUTE_ALERT_MATCHED, Part.PUSH, PARAMS, reader("en", false)))
			.isEqualTo("Rides for your alert are available.");
		assertThat(texts.render(NoticeType.DOCUMENT_EXPIRING, Part.BODY, with(0), reader("en", false)))
			.isEqualTo("Libre (ownership): today is the last day. Send the new one now to keep driving.");
		// No variant of its own.
		assertThat(texts.render(NoticeType.RIDE_CANCELLED, Part.PUSH, one, reader("en", false))).isNotBlank();
	}

	@Test
	void anSmsIsShort() {
		for (NoticeType type : NoticeType.values()) {
			if (type.smsFallback()) {
				String english = texts.render(type, Part.SMS, PARAMS, reader("en", false));
				String amharic = texts.render(type, Part.SMS, PARAMS, reader("am", true));
				assertThat(SmsSegments.count(english)).as(english).isEqualTo(1);
				assertThat(SmsSegments.count(amharic)).as(amharic + " " + amharic.length()).isLessThanOrEqualTo(2);
			}
		}
	}

	@Test
	void countsSegmentsLikeTheOperators() {
		assertThat(SmsSegments.count("a".repeat(160))).isEqualTo(1);
		assertThat(SmsSegments.count("a".repeat(161))).isEqualTo(2);
		assertThat(SmsSegments.count("[".repeat(81))).isEqualTo(2);
		assertThat(SmsSegments.count("ሀ".repeat(70))).isEqualTo(1);
		assertThat(SmsSegments.count("ሀ".repeat(71))).isEqualTo(2);
		assertThat(SmsSegments.count("ሀ".repeat(135))).isEqualTo(3);
	}

	@Test
	void whatIsStoredReadsBackTheSame() {
		NoticeJson json = new NoticeJson(JsonMapper.builder().build());
		assertThat(json.params(json.params(PARAMS))).isEqualTo(PARAMS);
		Target target = new Target(TargetKind.RIDE, UUID.randomUUID(), Map.of("pickup", "p", "seats", "1"));
		assertThat(json.target(json.target(target))).isEqualTo(target);
		assertThat(json.target((Target) null)).isNull();
		assertThat(NoticeJson.targetMembers(new Target(TargetKind.BOOKING, UUID.randomUUID(), null)))
			.containsOnlyKeys("kind", "id");
	}

	private static Map<String, Param> with(int count) {
		Map<String, Param> params = new java.util.HashMap<>(PARAMS);
		params.put("count", new Count(count));
		return params;
	}

	private static Set<String> keys(Properties bundle) {
		return bundle.stringPropertyNames()
			.stream()
			.filter(key -> key.startsWith("notify."))
			.collect(Collectors.toCollection(TreeSet::new));
	}

	private static Properties bundle(String name) {
		Properties properties = new Properties();
		try (var in = new InputStreamReader(NoticeTextsTest.class.getClassLoader().getResourceAsStream(name),
				StandardCharsets.UTF_8)) {
			properties.load(in);
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		return properties;
	}

}
