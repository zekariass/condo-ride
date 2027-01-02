package com.condoride.api.payment.infrastructure;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.platform.security.DevOnlyEndpoint;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

/**
 * Both providers, played by this server ({@code condoride.payments.test-provider=true}). It refuses to start unless the
 * {@code local} or {@code test} profile is active.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(TestPaymentProviders.PROPERTY)
class TestPaymentProviders {

	static final String PROPERTY = "condoride.payments.test-provider";

	private final String page;

	TestPaymentProviders(@Value("${condoride.payments.test-page:http://localhost/test-payment}") String page,
			Environment environment) {
		DevOnlyEndpoint.requireDevelopmentProfile(environment, PROPERTY);
		this.page = page;
	}

	@Bean
	@Primary
	TestPaymentProvider testArifPay(JsonMapper json) {
		return new TestPaymentProvider(Provider.ARIFPAY, page, json);
	}

	@Bean
	TestPaymentProvider testChapa(JsonMapper json) {
		return new TestPaymentProvider(Provider.CHAPA, page, json);
	}

}
