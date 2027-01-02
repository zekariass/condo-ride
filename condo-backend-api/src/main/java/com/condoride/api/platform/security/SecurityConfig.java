package com.condoride.api.platform.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;

import com.condoride.api.platform.metrics.MetricsProperties;
import com.condoride.api.platform.web.problem.ProblemResponseWriter;
import com.nimbusds.jose.jwk.ECKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Stateless API security (technical design §20). Four chains:
 * <ol>
 * <li>{@code /actuator/prometheus}: the monitoring only, with its own token ({@link MetricsProperties});</li>
 * <li>API docs (only served when springdoc is enabled);</li>
 * <li>{@code /admin/v1/**}: staff tokens ({@code aud=condo-ride-admin}) only, whose server-side session
 * ({@code sid} claim) is still active ({@link StaffSessionCheck}), and little else until a temporary password has been
 * changed ({@link StaffPasswordGate});</li>
 * <li>everything else, including {@code /v1/**}: rider/driver tokens ({@code aud=condo-ride-app}) only.</li>
 * </ol>
 * Everything is denied unless listed as public here or authenticated. Role and ownership checks happen in the
 * application services. Development-only public paths come from {@link DevOnlyEndpoint} beans, so they are open
 * exactly when the endpoint exists.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfig {

	private static final String[] API_DOCS = { "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**" };

	private static final String CSP = "default-src 'none'; frame-ancestors 'none'";

	@Bean
	@Order(0)
	SecurityFilterChain metricsSecurity(HttpSecurity http, ProblemResponseWriter problems, MetricsProperties metrics) {
		http.securityMatcher("/actuator/prometheus");
		common(http, problems);
		http.authorizeHttpRequests(auth -> auth.anyRequest()
			.access((user, request) -> new AuthorizationDecision(
					metrics.on() && shows(request.getRequest().getHeader(HttpHeaders.AUTHORIZATION), metrics.token()))));
		return http.build();
	}

	/** Takes the same time however much of the token is right. */
	private static boolean shows(String authorization, String token) {
		return authorization != null && MessageDigest.isEqual(authorization.getBytes(StandardCharsets.UTF_8),
				("Bearer " + token).getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * OpenAPI JSON and Swagger UI, only served when springdoc is enabled (local and staging profiles).
	 * Kept apart so the API's strict Content-Security-Policy does not block the Swagger UI scripts.
	 */
	@Bean
	@Order(1)
	SecurityFilterChain apiDocsSecurity(HttpSecurity http) {
		http.securityMatcher(API_DOCS)
			.csrf(csrf -> csrf.disable())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
		return http.build();
	}

	@Bean
	@Order(2)
	SecurityFilterChain adminSecurity(HttpSecurity http, ProblemResponseWriter problems, ECKey jwtSigningKey,
			AuthProperties properties, StaffSessionCheck staffSessions) {
		http.securityMatcher("/admin/v1/**");
		common(http, problems);
		http.authorizeHttpRequests(auth -> auth
			.requestMatchers(HttpMethod.POST, "/admin/v1/auth/login", "/admin/v1/auth/mfa/verify",
					"/admin/v1/auth/mfa/enrol", "/admin/v1/auth/mfa/enrol/confirm")
			.permitAll()
			.anyRequest()
			.authenticated())
			.oauth2ResourceServer(resource -> resource
				.jwt(jwt -> jwt
					.decoder(JwtConfig.decoderFor(jwtSigningKey, properties, AuthProperties.STAFF_AUDIENCE,
							StaffSessionCheck.validator(staffSessions)))
					.jwtAuthenticationConverter(JwtConfig.authenticationConverter()))
				.authenticationEntryPoint(problems.authenticationEntryPoint())
				.accessDeniedHandler(problems.accessDeniedHandler()))
			.addFilterAfter(new StaffPasswordGate(staffSessions, problems), AuthorizationFilter.class);
		return http.build();
	}

	@Bean
	@Order(3)
	SecurityFilterChain apiSecurity(HttpSecurity http, ProblemResponseWriter problems, ECKey jwtSigningKey,
			AuthProperties properties, List<DevOnlyEndpoint> devEndpoints, Environment environment) {
		common(http, problems);
		if (!devEndpoints.isEmpty()) {
			DevOnlyEndpoint.requireDevelopmentProfile(environment, "A development-only endpoint");
		}
		http.authorizeHttpRequests(auth -> {
			auth.requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
				.requestMatchers(HttpMethod.GET, "/v1/app-config").permitAll()
				.requestMatchers(HttpMethod.POST, "/v1/auth/otp", "/v1/auth/otp/verify", "/v1/auth/token/refresh",
						"/v1/auth/logout")
				.permitAll()
				// The token in the path is the permission (safety.SharedTrips).
				.requestMatchers(HttpMethod.GET, "/public/v1/trip-shares/*").permitAll()
				.requestMatchers(HttpMethod.GET, "/public/v1/routes").permitAll()
				// A webhook only makes the server ask the provider (payment.PaymentWebhooks); signatures are checked there.
				.requestMatchers(HttpMethod.POST, "/webhooks/*").permitAll()
				.requestMatchers("/error").permitAll()
				// Only the upgrade is open: the token comes in the first frame, never in the URL (platform.realtime).
				.requestMatchers(HttpMethod.GET, "/ws").permitAll();
			// Local development and tests only, for example the SMS that would have been sent (DevSmsInbox).
			devEndpoints.forEach(endpoint -> endpoint.publicGetPaths()
				.forEach(path -> auth.requestMatchers(HttpMethod.GET, path).permitAll()));
			auth.anyRequest().authenticated();
		})
			.oauth2ResourceServer(resource -> resource
				.jwt(jwt -> jwt.decoder(JwtConfig.decoderFor(jwtSigningKey, properties, AuthProperties.USER_AUDIENCE))
					.jwtAuthenticationConverter(JwtConfig.authenticationConverter()))
				.authenticationEntryPoint(problems.authenticationEntryPoint())
				.accessDeniedHandler(problems.accessDeniedHandler()));
		return http.build();
	}

	/**
	 * Only the public website may read from a browser on another origin, and only what is public anyway
	 * ({@code /public/v1}). The apps are not browsers, and the console talks to the API from its own server.
	 */
	@Bean
	CorsConfigurationSource corsConfigurationSource(@Value("${condoride.network.website-origin}") String websiteOrigin) {
		CorsConfiguration website = new CorsConfiguration();
		website.setAllowedOrigins(List.of(websiteOrigin));
		website.setAllowedMethods(List.of("GET"));
		website.setMaxAge(Duration.ofHours(1));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/public/v1/**", website);
		return source;
	}

	private static void common(HttpSecurity http, ProblemResponseWriter problems) {
		http.csrf(csrf -> csrf.disable())
			.cors(cors -> {
			})
			.httpBasic(basic -> basic.disable())
			.formLogin(form -> form.disable())
			.logout(logout -> logout.disable())
			.requestCache(cache -> cache.disable())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.exceptionHandling(errors -> errors.authenticationEntryPoint(problems.authenticationEntryPoint())
				.accessDeniedHandler(problems.accessDeniedHandler()))
			.headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(CSP)));
	}

}
