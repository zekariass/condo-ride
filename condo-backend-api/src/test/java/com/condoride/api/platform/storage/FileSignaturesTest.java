package com.condoride.api.platform.storage;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FileSignaturesTest {

	@Test
	void recognisesOnlyTheAcceptedTypes() {
		assertThat(FileSignatures.contentTypeOf(new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0 }))
			.contains("image/jpeg");
		assertThat(FileSignatures.contentTypeOf(new byte[] { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' }))
			.contains("image/png");
		assertThat(FileSignatures.contentTypeOf("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).contains("application/pdf");
		assertThat(FileSignatures.contentTypeOf("<html>%P".getBytes(StandardCharsets.US_ASCII))).isEmpty();
		assertThat(FileSignatures.contentTypeOf(new byte[] { (byte) 0x89, 'P' })).isEmpty();
		assertThat(FileSignatures.contentTypeOf(new byte[0])).isEmpty();
	}

}
