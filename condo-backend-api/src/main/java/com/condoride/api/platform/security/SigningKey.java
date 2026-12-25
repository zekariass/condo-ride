package com.condoride.api.platform.security;

import java.text.ParseException;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The EC P-256 key that signs access tokens with ES256. ES256 is used instead of EdDSA because the JDK and
 * Spring Security support it without extra libraries (decision W-6). Generate one with
 * {@code scripts/generate-signing-key.sh}.
 */
final class SigningKey {

	private static final Logger log = LoggerFactory.getLogger(SigningKey.class);

	private SigningKey() {
	}

	static ECKey load(AuthProperties properties) {
		String jwk = properties.signingJwk();
		if (jwk == null || jwk.isBlank()) {
			return ephemeral(properties);
		}
		try {
			ECKey key = ECKey.parse(jwk);
			if (!Curve.P_256.equals(key.getCurve()) || !key.isPrivate()) {
				throw new IllegalStateException("condoride.auth.signing-jwk must be a private EC P-256 JWK");
			}
			if (key.getKeyID() == null) {
				throw new IllegalStateException("condoride.auth.signing-jwk must have a \"kid\"");
			}
			return key;
		}
		catch (ParseException ex) {
			throw new IllegalStateException("condoride.auth.signing-jwk is not valid JWK JSON", ex);
		}
	}

	private static ECKey ephemeral(AuthProperties properties) {
		if (!properties.allowEphemeralSigningKey()) {
			throw new IllegalStateException(
					"condoride.auth.signing-jwk (CONDO_JWT_SIGNING_JWK) is required in this environment");
		}
		log.warn("No JWT signing key configured: using a throwaway key. Tokens will not survive a restart.");
		try {
			return new ECKeyGenerator(Curve.P_256).keyUse(KeyUse.SIGNATURE).keyID("ephemeral").generate();
		}
		catch (JOSEException ex) {
			throw new IllegalStateException("cannot generate an EC key", ex);
		}
	}

}
