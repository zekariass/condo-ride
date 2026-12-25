package com.condoride.api.platform.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Field-level encryption settings (technical design §20.1, §20.3).
 *
 * @param dataEncryptionKey base64 of 32 random bytes ({@code CONDO_DATA_ENCRYPTION_KEY}); generate one with
 * {@code openssl rand -base64 32}. Required in every environment: only {@code application-local.yaml} and the tests
 * set a fixed, publicly known development key, which the application refuses under {@code staging} and {@code prod}.
 */
@ConfigurationProperties("condoride.crypto")
public record CryptoProperties(String dataEncryptionKey) {
}
