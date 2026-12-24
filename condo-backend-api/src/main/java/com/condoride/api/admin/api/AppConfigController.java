package com.condoride.api.admin.api;

import java.time.Duration;

import com.condoride.api.admin.application.AppConfigService;
import com.condoride.api.admin.application.AppConfigService.AppConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "App config")
class AppConfigController {

	private final AppConfigService service;

	AppConfigController(AppConfigService service) {
		this.service = service;
	}

	@GetMapping("/v1/app-config")
	@Operation(operationId = "getAppConfig", summary = "Minimum app version, visible feature flags, policy versions and emergency numbers")
	ResponseEntity<AppConfig> appConfig() {
		return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
			.body(service.current());
	}

}
