package com.condoride.api.payment.application;

import java.util.List;

import org.junit.jupiter.api.Test;

import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

class CashPaymentTest {

	/** Cash first was the plan before D-35. The local profile and the tests switch it on for themselves. */
	@Test
	void cashIsOffAsDelivered() throws Exception {
		for (String file : List.of("application.yaml", "application-staging.yaml", "application-prod.yaml")) {
			for (PropertySource<?> source : new YamlPropertySourceLoader().load(file, new ClassPathResource(file))) {
				Object cash = source.getProperty("condoride.payments.cash");
				assertThat(cash).as(file).isIn(file.equals("application.yaml") ? new Object[] { false } : new Object[] { null, false });
			}
		}
	}

}
