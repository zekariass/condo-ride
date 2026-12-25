package com.condoride.api.geo.application;

import com.condoride.api.platform.persistence.Geo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RouteLineTest {

	/** East for 0.1 degrees, 10 000 m by the route's own measure. */
	private final RouteLine straight = new RouteLine(Geo.line(9.0, 38.7, 9.0, 38.75, 9.0, 38.8), 10_000);

	/** Out to the east and back on the other side of the same road, 10 m to the north. */
	private final RouteLine outAndBack = new RouteLine(Geo.line(9.0, 38.7, 9.0, 38.8, 9.0001, 38.8, 9.0001, 38.7),
			20_000);

	@Test
	void aPointIsPlacedInProportionToTheLength() {
		assertThat(straight.locate(new LatLng(9.0005, 38.72), 0, Integer.MAX_VALUE, 200)).contains(2000);
		assertThat(straight.locate(new LatLng(9.0, 38.6995), 0, Integer.MAX_VALUE, 200)).contains(0);
		assertThat(straight.locate(new LatLng(9.0, 38.8005), 0, Integer.MAX_VALUE, 200)).contains(10_000);
	}

	@Test
	void aPointFarFromTheLineHasNoPlace() {
		assertThat(straight.locate(new LatLng(9.01, 38.72), 0, Integer.MAX_VALUE, 200)).isEmpty();
	}

	@Test
	void onlyThePartBetweenTheOffsetsCounts() {
		// 50 m behind: the nearest place still ahead. 2 km behind: nothing.
		assertThat(straight.locate(new LatLng(9.0, 38.7295), 3000, Integer.MAX_VALUE, 200)).contains(3000);
		assertThat(straight.locate(new LatLng(9.0, 38.71), 3000, Integer.MAX_VALUE, 200)).isEmpty();
		assertThat(straight.locate(new LatLng(9.0, 38.79), 3000, 5000, 200)).isEmpty();
	}

	@Test
	void aRoadThatIsUsedTwiceCountsOnItsFirstPass() {
		LatLng nearerToTheWayBack = new LatLng(9.0001, 38.72);
		assertThat(outAndBack.locate(nearerToTheWayBack, 0, Integer.MAX_VALUE, 200).orElseThrow()).isBetween(1950, 2050);
		assertThat(outAndBack.locate(nearerToTheWayBack, 12_000, Integer.MAX_VALUE, 200).orElseThrow())
			.isBetween(17_950, 18_050);
	}

}
