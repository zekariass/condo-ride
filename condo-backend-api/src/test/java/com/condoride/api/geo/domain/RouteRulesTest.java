package com.condoride.api.geo.domain;

import java.util.List;

import com.condoride.api.geo.domain.RouteOffsets.Offset;
import org.junit.jupiter.api.Test;

import static com.condoride.api.geo.domain.RouteStatus.ACTIVE;
import static com.condoride.api.geo.domain.RouteStatus.DRAFT;
import static com.condoride.api.geo.domain.RouteStatus.PAUSED;
import static com.condoride.api.geo.domain.RouteStatus.RETIRED;
import static org.assertj.core.api.Assertions.assertThat;

class RouteRulesTest {

	@Test
	void statusTransitions() {
		assertThat(DRAFT.canMoveTo(ACTIVE)).isTrue();
		assertThat(DRAFT.canMoveTo(PAUSED)).isFalse();
		assertThat(ACTIVE.canMoveTo(PAUSED)).isTrue();
		assertThat(PAUSED.canMoveTo(ACTIVE)).isTrue();
		assertThat(ACTIVE.canMoveTo(DRAFT)).isFalse();
		for (RouteStatus status : RouteStatus.values()) {
			assertThat(status.canMoveTo(RETIRED)).isTrue();
			assertThat(status.canMoveTo(status)).isTrue();
		}
		assertThat(RETIRED.canMoveTo(ACTIVE)).isFalse();
		assertThat(ACTIVE.needsVersion()).isTrue();
		assertThat(PAUSED.needsVersion()).isFalse();
	}

	@Test
	void offsetsUseLegDurationsWhenTheRouteWasRouted() {
		List<Offset> offsets = RouteOffsets.compute(List.of(0.0, 0.4, 1.0), 10_000, 900, List.of(300, 600));
		assertThat(offsets).containsExactly(new Offset(0, 0), new Offset(4000, 300), new Offset(10_000, 900));
	}

	@Test
	void offsetsNeverExceedTheRouteDuration() {
		List<Offset> offsets = RouteOffsets.compute(List.of(0.0, 0.5, 1.0), 1000, 100, List.of(51, 50));
		assertThat(offsets.getLast()).isEqualTo(new Offset(1000, 100));
	}

	@Test
	void offsetsAreProportionalWithoutLegsAndNeverDecrease() {
		List<Offset> offsets = RouteOffsets.compute(List.of(0.0, 0.5, 0.49999, 1.2), 1000, 100, List.of());
		assertThat(offsets).containsExactly(new Offset(0, 0), new Offset(500, 50), new Offset(500, 50),
				new Offset(1000, 100));
	}

}
