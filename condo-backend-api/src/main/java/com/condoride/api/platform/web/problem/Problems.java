package com.condoride.api.platform.web.problem;

import java.util.Locale;

import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.web.CorrelationId;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

/** Builds problem responses in the shape of API specification §1.5, with localised title and detail. */
@Component
public class Problems {

	private final MessageSource messages;

	private final Tally tally;

	Problems(MessageSource messages, Tally tally) {
		this.messages = messages;
		this.tally = tally;
	}

	public ProblemDetail of(ErrorCode code) {
		return of(code, null);
	}

	public ProblemDetail of(ErrorCode code, String detailKey, Object... args) {
		Locale locale = LocaleContextHolder.getLocale();
		ProblemDetail problem = ProblemDetail.forStatus(code.status());
		problem.setType(code.type());
		problem.setTitle(message("problem." + code.name() + ".title", new Object[0], locale,
				code.status().getReasonPhrase()));
		String key = detailKey != null ? detailKey : "problem." + code.name() + ".detail";
		problem.setDetail(message(key, args, locale, null));
		return decorate(problem, code);
	}

	public ProblemDetail of(ApiException ex) {
		ProblemDetail problem = of(ex.code(), ex.detailKey(), ex.detailArgs());
		ex.properties().forEach(problem::setProperty);
		return problem;
	}

	/** Adds the {@code code} and {@code correlationId} members and normalises type and title. */
	public ProblemDetail decorate(ProblemDetail problem, ErrorCode code) {
		Locale locale = LocaleContextHolder.getLocale();
		problem.setType(code.type());
		problem.setTitle(message("problem." + code.name() + ".title", new Object[0], locale,
				problem.getTitle() != null ? problem.getTitle() : code.status().getReasonPhrase()));
		if (problem.getDetail() == null) {
			problem.setDetail(message("problem." + code.name() + ".detail", new Object[0], locale, null));
		}
		problem.setProperty("code", code.name());
		tally.count("condoride.refusals", "code", code.name());
		String correlationId = CorrelationId.current();
		if (correlationId != null) {
			problem.setProperty("correlationId", correlationId);
		}
		return problem;
	}

	private String message(String key, Object[] args, Locale locale, String fallback) {
		return messages.getMessage(key, args, fallback, locale);
	}

}
