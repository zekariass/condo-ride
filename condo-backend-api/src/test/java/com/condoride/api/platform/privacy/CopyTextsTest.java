package com.condoride.api.platform.privacy;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Name;
import com.condoride.api.platform.privacy.DataCopy.Weekdays;
import com.condoride.api.platform.privacy.DataCopy.Word;
import org.junit.jupiter.api.Test;

import org.springframework.context.NoSuchMessageException;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CopyTextsTest {

	private static final Properties EN = bundle("messages.properties");

	private static final Properties AM = bundle("messages_am.properties");

	@Test
	void everyTextExistsInBothLanguages() {
		assertThat(keys(AM)).isEqualTo(keys(EN));
		for (Chapter chapter : Chapter.values()) {
			assertThat(EN).containsKey("copy.chapter." + chapter);
		}
	}

	@Test
	void writesEveryKindOfCellInTheLanguageOfThePerson() {
		assertThat(page("en")).contains("<html lang=\"en\">", "<h2>Account</h2>", "<th>Note</th>",
				"<td>2026-12-28 07:30</td>", "<td>ETB 1,250.50</td>", "<td>Mon, Fri</td>", "<td>Jemo</td>",
				"<td>Cancelled</td>", "<td>Yes</td>", "<td>–</td>");
		assertThat(page("am")).contains("<html lang=\"am\">", "<td>ጀሞ</td>", "<td>ሰኞ, ዓርብ</td>", "<td>ተሰርዟል</td>");
	}

	/** People write what they want, and the page is opened outside the app. */
	@Test
	void nothingOnThePageCanRun() {
		String page = page("en");
		assertThat(page).contains("&lt;script&gt;alert(&#39;1&#39;)&lt;/script&gt;", "default-src 'none'")
			.doesNotContain("<script");
	}

	@Test
	void aChapterWithoutRowsIsLeftOutAndAColumnWithoutWordsIsAMistake() {
		DataCopy copy = new DataCopy(messages(), "en");
		copy.table(Chapter.VEHICLES, "plate");
		assertThat(copy.html(Instant.now())).doesNotContain("Vehicles");
		assertThatThrownBy(() -> copy.table(Chapter.RIDES, "nonsense")).isInstanceOf(NoSuchMessageException.class);
		assertThatThrownBy(() -> copy.table(Chapter.DEVICES, "device").row("a", "b"))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private static String page(String language) {
		DataCopy copy = new DataCopy(messages(), language);
		copy.table(Chapter.ACCOUNT, "at", "amount", "days", "from", "status", "read", "to", "note")
			.row(Instant.parse("2026-12-28T04:30:00Z"), Money.etb(125_050), new Weekdays(0b0010001), new Name("Jemo", "ጀሞ"),
					new Word("CANCELLED"), true, null, "<script>alert('1')</script>");
		return copy.html(Instant.parse("2026-12-28T05:00:00Z"));
	}

	private static ResourceBundleMessageSource messages() {
		ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
		messages.setBasename("messages");
		messages.setDefaultEncoding("UTF-8");
		messages.setFallbackToSystemLocale(false);
		return messages;
	}

	private static Set<String> keys(Properties bundle) {
		return bundle.stringPropertyNames()
			.stream()
			.filter(key -> key.startsWith("copy.") || key.startsWith("sms.account."))
			.collect(Collectors.toSet());
	}

	private static Properties bundle(String name) {
		try (var in = new InputStreamReader(CopyTextsTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8)) {
			Properties bundle = new Properties();
			bundle.load(in);
			return bundle;
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
