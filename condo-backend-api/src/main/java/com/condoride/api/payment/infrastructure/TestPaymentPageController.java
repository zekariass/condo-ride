package com.condoride.api.payment.infrastructure;

import java.util.List;

import com.condoride.api.payment.application.PaymentProvider.Outcome;
import com.condoride.api.payment.application.PaymentProvider.Verification;
import com.condoride.api.payment.infrastructure.TestPaymentProvider.Played;
import com.condoride.api.platform.security.DevOnlyEndpoint;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * The page of {@link TestPaymentProvider}: local development and tests only. Two links, pay or fail; the server finds out
 * by asking, like for a provider that sends no webhooks.
 */
@Hidden
@RestController
@ConditionalOnBooleanProperty(TestPaymentProviders.PROPERTY)
class TestPaymentPageController implements DevOnlyEndpoint {

	static final String PATH = "/dev/v1/test-payment";

	private final List<TestPaymentProvider> providers;

	TestPaymentPageController(List<TestPaymentProvider> providers) {
		this.providers = providers;
	}

	@Override
	public List<String> publicGetPaths() {
		return List.of(PATH);
	}

	@GetMapping(path = PATH, produces = MediaType.TEXT_HTML_VALUE)
	String page(@RequestParam String reference, @RequestParam(required = false) String become) {
		TestPaymentProvider provider = providers.stream()
			.filter(any -> any.find(reference).isPresent())
			.findFirst()
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if ("paid".equals(become)) {
			provider.pay(reference);
		}
		else if ("failed".equals(become)) {
			provider.answer(reference, Verification.of(Outcome.FAILED));
		}
		Played payment = provider.find(reference).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		String here = "?reference=" + HtmlUtils.htmlEscape(reference) + "&amp;become=";
		return """
				<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><title>Test payment</title>
				<meta name="viewport" content="width=device-width, initial-scale=1"></head><body>
				<h1>Test payment: no money moves</h1><p>ETB %s, now %s</p>
				<p><a href="%spaid">Pay</a></p><p><a href="%sfailed">Let it fail</a></p><p><a href="%s">Back</a></p>
				</body></html>
				""".formatted(java.math.BigDecimal.valueOf(payment.amount().amountMinor(), 2), payment.answer().outcome(),
				here, here, HtmlUtils.htmlEscape(payment.returnUrl().toString()));
	}

}
