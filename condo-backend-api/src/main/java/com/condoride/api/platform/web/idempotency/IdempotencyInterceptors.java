package com.condoride.api.platform.web.idempotency;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

/** Registers the idempotency interceptor for the app and admin APIs; keeps its implementation package-private. */
@Component
public class IdempotencyInterceptors {

	private final IdempotencyInterceptor interceptor;

	IdempotencyInterceptors(IdempotencyInterceptor interceptor) {
		this.interceptor = interceptor;
	}

	public void register(InterceptorRegistry registry) {
		registry.addInterceptor(interceptor).addPathPatterns("/v1/**", "/admin/v1/**");
	}

}
