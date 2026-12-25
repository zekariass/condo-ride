package com.condoride.api.platform.security;

import java.time.Clock;
import java.util.Optional;

import com.nimbusds.jose.jwk.ECKey;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

/**
 * Checks rider and driver access tokens that do not come in an HTTP {@code Authorization} header, such as the one in
 * the WebSocket's CONNECT frame. The same rules as {@code /v1}: staff tokens never pass.
 */
@Component
public class UserTokens {

	private final JwtDecoder decoder;

	private final Clock clock;

	UserTokens(ECKey jwtSigningKey, AuthProperties properties, Clock clock) {
		this.decoder = JwtConfig.decoderFor(jwtSigningKey, properties, AuthProperties.USER_AUDIENCE);
		this.clock = clock;
	}

	/** Empty for a token that is not valid now. No allowance for clock differences: a connection outlives the check. */
	public Optional<Jwt> verify(String token) {
		try {
			return Optional.of(decoder.decode(token))
				.filter(jwt -> jwt.getSubject() != null && jwt.getExpiresAt() != null
						&& jwt.getExpiresAt().isAfter(clock.instant()));
		}
		catch (JwtException ex) {
			return Optional.empty();
		}
	}

}
