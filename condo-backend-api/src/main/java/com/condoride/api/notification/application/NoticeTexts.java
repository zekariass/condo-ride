package com.condoride.api.notification.application;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.condoride.api.notification.application.Notice.Amount;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Code;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Word;
import com.condoride.api.notification.application.Recipients.Recipient;
import com.condoride.api.platform.money.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/**
 * Turns a message into words: {@code notify.<TYPE>.title}, {@code .body}, {@code .push} and {@code .sms} in
 * {@code messages*.properties}, with parameters by name ({@code {from}}). A text may have a variant for one and for
 * none, {@code notify.<TYPE>.body.one} and {@code .zero}, chosen by the parameter {@code count}.
 */
@Component
class NoticeTexts {

	enum Part {

		TITLE, BODY, PUSH, SMS

	}

	private static final Logger log = LoggerFactory.getLogger(NoticeTexts.class);

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-zA-Z]+)}");

	private final MessageSource messages;

	NoticeTexts(MessageSource messages) {
		this.messages = messages;
	}

	String render(NoticeType type, Part part, Map<String, Param> params, Recipient reader) {
		Locale locale = Locale.forLanguageTag(reader.language());
		String key = "notify." + type + "." + part.name().toLowerCase(Locale.ROOT);
		String text = null;
		if (params.get("count") instanceof Count(int count) && count <= 1) {
			text = messages.getMessage(key + (count == 1 ? ".one" : ".zero"), null, null, locale);
		}
		if (text == null) {
			text = messages.getMessage(key, null, locale);
		}
		return PLACEHOLDER.matcher(text).replaceAll(match -> {
			Param param = params.get(match.group(1));
			if (param == null) {
				log.error("{} has no parameter {}", key, match.group(1));
				return "";
			}
			return Matcher.quoteReplacement(write(param, reader, locale));
		});
	}

	private String write(Param param, Recipient reader, Locale locale) {
		return switch (param) {
			case Name name -> locale.getLanguage().equals("am") ? name.am() : name.en();
			case At at -> AddisTimes.dayAndTime(at.value(), reader);
			case Count count -> Integer.toString(count.value());
			case Amount amount -> money(amount.value(), locale);
			case Code code -> code.value();
			case Word word -> messages.getMessage("notify.word." + word.key(), null, locale);
		};
	}

	/** Like the app: ETB 1,000 or 1,000 ብር, santim only when there are any. */
	private static String money(Money money, Locale locale) {
		long santim = money.amountMinor() % 100;
		String number = String.format(Locale.ROOT, "%,d", money.amountMinor() / 100)
				+ (santim == 0 ? "" : String.format(Locale.ROOT, ".%02d", santim));
		boolean amharicBirr = locale.getLanguage().equals("am") && money.currency().equals("ETB");
		return amharicBirr ? number + " ብር" : money.currency() + " " + number;
	}

}
