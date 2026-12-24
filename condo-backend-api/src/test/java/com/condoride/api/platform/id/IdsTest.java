package com.condoride.api.platform.id;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdsTest {

	@Test
	void generatesVersion7WithRfcVariant() {
		UUID id = Ids.newId();
		assertThat(id.version()).isEqualTo(7);
		assertThat(id.variant()).isEqualTo(2);
	}

	@Test
	void embedsTheMillisecondTimestamp() {
		long millis = 1_766_534_400_000L; // 2025-12-24T00:00:00Z
		assertThat(Ids.timestampOf(Ids.uuidV7(millis))).isEqualTo(millis);
	}

	@Test
	void idsFromLaterMillisecondsSortAfterEarlierOnes() {
		UUID earlier = Ids.uuidV7(1_000_000L);
		UUID later = Ids.uuidV7(1_000_001L);
		assertThat(earlier.toString()).isLessThan(later.toString());
	}

	@Test
	void doesNotRepeat() {
		Set<UUID> ids = new HashSet<>();
		for (int i = 0; i < 100_000; i++) {
			ids.add(Ids.newId());
		}
		assertThat(ids).hasSize(100_000);
	}

	@Test
	void rejectsNonV7() {
		assertThatThrownBy(() -> Ids.timestampOf(UUID.randomUUID())).isInstanceOf(IllegalArgumentException.class);
	}

}
