package com.condoride.api.platform.privacy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;

import org.springframework.context.MessageSource;
import org.springframework.web.util.HtmlUtils;

/**
 * Everything Condo Ride knows about one person, as one page that a person can read and a program can take apart: a table
 * per chapter, in the person's language. The words are {@code copy.*} in {@code messages*.properties}. Times are plain
 * dates and the 24-hour clock of Addis Ababa, whatever the app shows, because the page outlives the app.
 */
public final class DataCopy {

	/** In the order of the page. */
	public enum Chapter {

		ACCOUNT, CONSENTS, DEVICES, TRUSTED_CONTACTS, SAVED_ROUTES, BOOKINGS, REPEATS, SEARCHES, CREDIT, INVITATIONS,
		DRIVER, DOCUMENTS, VEHICLES, RIDES, SCHEDULES, COMMISSION, STATEMENT, PAYMENTS, REWARDS, MESSAGES, MESSAGE_SETTINGS, CHATS,
		RATINGS_GIVEN, RATINGS_RECEIVED, SUPPORT, CALLS_FOR_HELP

	}

	private static final DateTimeFormatter MINUTES = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
		.withZone(TimeConfig.ADDIS_ABABA);

	private static final String STYLE = """
			body{font:16px/1.5 system-ui,sans-serif;color:#1b1f24;margin:0 auto;padding:24px;max-width:1000px}
			h1{font-size:26px}h2{font-size:19px;margin:32px 0 8px}p{color:#4a525c}
			.t{overflow-x:auto}table{border-collapse:collapse;width:100%;font-size:14px}
			th,td{text-align:left;vertical-align:top;padding:8px 12px 8px 0;border-bottom:1px solid #dfe3e8}
			td{white-space:pre-line}""";

	private final MessageSource messages;

	private final Locale locale;

	private final Map<Chapter, Table> chapters = new EnumMap<>(Chapter.class);

	/** @param language {@code am}, or English for anything else */
	public DataCopy(MessageSource messages, String language) {
		this.messages = messages;
		this.locale = Locale.forLanguageTag("am".equals(language) ? "am" : "en");
	}

	/** Starts a chapter. One without rows does not appear on the page. @param columns keys of {@code copy.column.*} */
	public Table table(Chapter chapter, String... columns) {
		Table table = new Table(Arrays.stream(columns).map(column -> text("copy.column." + column)).toList());
		if (chapters.put(chapter, table) != null) {
			throw new IllegalStateException("there are two chapters " + chapter);
		}
		return table;
	}

	/** A name in both languages. */
	public record Name(String en, String am) {
	}

	/** Days as bits: 0 = Monday … 6 = Sunday. */
	public record Weekdays(int bits) {
	}

	/** A code whose words are {@code copy.word.<code>}, for codes that are not enums. */
	public record Word(String code) {
	}

	public final class Table {

		private final List<String> columns;

		private final List<List<String>> rows = new ArrayList<>();

		private Table(List<String> columns) {
			this.columns = columns;
		}

		/**
		 * @param cells one for each column: text as it is, times, amounts, enums and the records of {@link DataCopy} in
		 * the person's language; {@code null} for nothing
		 */
		public Table row(Object... cells) {
			if (cells.length != columns.size()) {
				throw new IllegalArgumentException("%d cells for %d columns".formatted(cells.length, columns.size()));
			}
			rows.add(Arrays.stream(cells).map(DataCopy.this::write).toList());
			return this;
		}

	}

	public String html(Instant now) {
		StringBuilder page = new StringBuilder();
		page.append("<!DOCTYPE html>\n<html lang=\"").append(locale.getLanguage()).append("\">\n<head>\n<meta charset=\"utf-8\">\n")
			// Nothing on this page may run or load anything, wherever it is opened.
			.append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\">\n")
			.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>")
			.append(escaped(text("copy.title")))
			.append("</title>\n<style>\n")
			.append(STYLE)
			.append("\n</style>\n</head>\n<body>\n<h1>")
			.append(escaped(text("copy.title")))
			.append("</h1>\n<p>")
			.append(escaped(text("copy.intro", write(now))))
			.append("</p>\n<p>")
			.append(escaped(text("copy.kept")))
			.append("</p>\n");
		chapters.forEach((chapter, table) -> {
			if (!table.rows.isEmpty()) {
				page.append("<h2>").append(escaped(text("copy.chapter." + chapter))).append("</h2>\n<div class=\"t\"><table>\n<tr>");
				table.columns.forEach(column -> page.append("<th>").append(escaped(column)).append("</th>"));
				page.append("</tr>\n");
				table.rows.forEach(row -> page.append(
						row.stream().map(cell -> "<td>" + escaped(cell) + "</td>").collect(Collectors.joining("", "<tr>", "</tr>\n"))));
				page.append("</table></div>\n");
			}
		});
		return page.append("</body>\n</html>\n").toString();
	}

	private String write(Object value) {
		return switch (value) {
			case null -> "–";
			case Instant instant -> MINUTES.format(instant);
			case LocalDate date -> date.toString();
			case LocalTime time -> "%02d:%02d".formatted(time.getHour(), time.getMinute());
			case Money money -> "%s %,d.%02d".formatted(money.currency(), money.amountMinor() / 100, Math.abs(money.amountMinor() % 100));
			case Name name -> locale.getLanguage().equals("am") ? name.am() : name.en();
			case Boolean yes -> text(yes ? "copy.yes" : "copy.no");
			case Enum<?> code -> word(code.name());
			case Word(String code) -> word(code);
			case Weekdays(int bits) -> IntStream.range(0, 7)
				.filter(day -> (bits & 1 << day) != 0)
				.mapToObj(day -> text("copy.day." + (day + 1)))
				.collect(Collectors.joining(", "));
			case Collection<?> several -> several.stream().map(this::write).collect(Collectors.joining(", "));
			default -> value.toString();
		};
	}

	/** A code without words appears as it is: better than leaving it out. */
	private String word(String code) {
		return code == null ? "–" : messages.getMessage("copy.word." + code, null, code, locale);
	}

	private String text(String key, Object... args) {
		return messages.getMessage(key, args, locale);
	}

	private static String escaped(String text) {
		return HtmlUtils.htmlEscape(text, "UTF-8");
	}

}
