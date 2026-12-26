package com.condoride.api.pricing.api;

import java.time.Duration;
import java.util.List;

import com.condoride.api.pricing.application.PublicRoutes;
import com.condoride.api.pricing.application.PublicRoutes.PublicRoute;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The routes on the website (API specification §2.7). Public: no person, trip or free seat is in it. */
@Tag(name = "Public")
@RestController
class PublicRouteController {

	private final PublicRoutes routes;

	PublicRouteController(PublicRoutes routes) {
		this.routes = routes;
	}

	@Operation(operationId = "listPublicRoutes", summary = "The routes that run now, with their stops and the lowest fare")
	@SecurityRequirements
	@GetMapping("/public/v1/routes")
	ResponseEntity<List<PublicRoute>> list(HttpServletRequest request) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
			.body(routes.list(request.getRemoteAddr()));
	}

}
