package com.condoride.api.platform.web;

import java.util.List;
import java.util.Locale;

import com.condoride.api.platform.web.idempotency.IdempotencyInterceptors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

/** Language selection ({@code Accept-Language: am | en}, API specification §1.2) and shared interceptors. */
@Configuration(proxyBeanMethods = false)
class WebConfig implements WebMvcConfigurer {

	static final Locale AMHARIC = Locale.of("am");

	private final IdempotencyInterceptors idempotency;

	WebConfig(IdempotencyInterceptors idempotency) {
		this.idempotency = idempotency;
	}

	@Bean
	LocaleResolver localeResolver() {
		AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
		resolver.setSupportedLocales(List.of(Locale.ENGLISH, AMHARIC));
		resolver.setDefaultLocale(Locale.ENGLISH);
		return resolver;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		idempotency.register(registry);
	}

}
