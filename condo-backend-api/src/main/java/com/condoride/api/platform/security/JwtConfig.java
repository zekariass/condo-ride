package com.condoride.api.platform.security;

import java.util.Collection;
import java.util.List;

import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** JWT signing and validation for both realms (technical design §20.1). */
@Configuration(proxyBeanMethods = false)
class JwtConfig {

	@Bean
	ECKey jwtSigningKey(AuthProperties properties) {
		return SigningKey.load(properties);
	}

	@Bean
	JwtEncoder jwtEncoder(ECKey jwtSigningKey) {
		return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwtSigningKey)));
	}

	/** Decoder for one audience. Not a bean: each security chain builds its own so Boot does not pick one. */
	static JwtDecoder decoderFor(ECKey key, AuthProperties properties, String audience) {
		return decoderFor(key, properties, audience, null);
	}

	/** As above, with one more check run after the signature, issuer, expiry and audience checks pass. */
	static JwtDecoder decoderFor(ECKey key, AuthProperties properties, String audience,
			OAuth2TokenValidator<Jwt> extra) {
		ImmutableJWKSet<SecurityContext> keys = new ImmutableJWKSet<>(new JWKSet(key.toPublicJWK()));
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(keys)
			.jwsAlgorithm(SignatureAlgorithm.ES256)
			.build();
		OAuth2TokenValidator<Jwt> standard = new DelegatingOAuth2TokenValidator<>(
				JwtValidators.createDefaultWithIssuer(properties.issuer()),
				new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(audience)));
		// The extra check (a database lookup for staff sessions) only runs for tokens that pass the standard ones.
		decoder.setJwtValidator(extra == null ? standard : jwt -> {
			OAuth2TokenValidatorResult result = standard.validate(jwt);
			return result.hasErrors() ? result : extra.validate(jwt);
		});
		return decoder;
	}

	/** {@code roles: ["PASSENGER"]} becomes the authority {@code ROLE_PASSENGER}; the principal name is the subject. */
	static Converter<Jwt, AbstractAuthenticationToken> authenticationConverter() {
		return jwt -> {
			List<String> roles = jwt.getClaimAsStringList(AccessTokens.ROLES_CLAIM);
			Collection<GrantedAuthority> authorities = roles == null ? List.of()
					: roles.stream().map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role)).toList();
			return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
		};
	}

}
