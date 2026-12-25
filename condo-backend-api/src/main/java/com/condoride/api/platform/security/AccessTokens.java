package com.condoride.api.platform.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/**
 * Issues short-lived access tokens for both realms. Riders/drivers get {@code aud=condo-ride-app}; staff get
 * {@code aud=condo-ride-admin}. Each security chain accepts only its own audience, so a user token can never call
 * the admin API and vice versa.
 */
@Component
public class AccessTokens {

	/** Claim holding role names; mapped to {@code ROLE_<name>} authorities. */
	public static final String ROLES_CLAIM = "roles";

	/** Claim of staff tokens holding the {@code identity.staff_sessions} id; checked on every {@code /admin/v1} call. */
	public static final String SESSION_CLAIM = "sid";

	private final JwtEncoder encoder;

	private final AuthProperties properties;

	private final Clock clock;

	AccessTokens(JwtEncoder encoder, AuthProperties properties, Clock clock) {
		this.encoder = encoder;
		this.properties = properties;
		this.clock = clock;
	}

	public IssuedToken issueForUser(UUID userId, Collection<String> roles) {
		return issue(userId, AuthProperties.USER_AUDIENCE, roles, properties.userAccessTokenTtl(), null);
	}

	/**
	 * A staff token for one server-side session. It lives as long as the session ({@code staffAccessTokenTtl});
	 * {@code /admin/v1} rejects it as soon as the session is revoked or the staff member is disabled.
	 */
	public IssuedToken issueForStaff(UUID staffId, UUID sessionId, Collection<String> roles) {
		return issue(staffId, AuthProperties.STAFF_AUDIENCE, roles, properties.staffAccessTokenTtl(), sessionId);
	}

	private IssuedToken issue(UUID subject, String audience, Collection<String> roles, Duration ttl, UUID sessionId) {
		Instant now = clock.instant();
		Instant expiresAt = now.plus(ttl);
		JwtClaimsSet.Builder builder = JwtClaimsSet.builder()
			.issuer(properties.issuer())
			.subject(subject.toString())
			.audience(List.of(audience))
			.issuedAt(now)
			.expiresAt(expiresAt)
			.id(Ids.newId().toString())
			.claim(ROLES_CLAIM, List.copyOf(roles));
		if (sessionId != null) {
			builder.claim(SESSION_CLAIM, sessionId.toString());
		}
		JwtClaimsSet claims = builder.build();
		JwsHeader header = JwsHeader.with(SignatureAlgorithm.ES256).build();
		String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
		return new IssuedToken(token, expiresAt);
	}

	public record IssuedToken(String value, Instant expiresAt) {
	}

}
