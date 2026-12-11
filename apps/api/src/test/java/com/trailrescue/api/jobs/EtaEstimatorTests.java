package com.trailrescue.api.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class EtaEstimatorTests {

	@Test
	void haversineMatchesKnownDistance() {
		// One degree of latitude is ~111.2 km.
		assertThat(EtaEstimator.haversineKm(43.0, -80.0, 44.0, -80.0)).isCloseTo(111.2, within(0.2));
		assertThat(EtaEstimator.haversineKm(43.45, -80.49, 43.45, -80.49)).isZero();
	}

	@Test
	void roundsUpToNearestFiveMinutesWithFiveMinuteMinimum() {
		assertThat(EtaEstimator.etaMinutes(0.0, 30)).isEqualTo(5);
		assertThat(EtaEstimator.etaMinutes(0.1, 30)).isEqualTo(5);
		assertThat(EtaEstimator.etaMinutes(2.4, 30)).isEqualTo(5);
		assertThat(EtaEstimator.etaMinutes(2.6, 30)).isEqualTo(10);
		assertThat(EtaEstimator.etaMinutes(9.9, 30)).isEqualTo(20);
		assertThat(EtaEstimator.etaMinutes(10.1, 30)).isEqualTo(25);
		assertThat(EtaEstimator.etaMinutes(30.0, 60)).isEqualTo(30);
	}

	@Test
	void coordinateOverloadUsesStraightLineDistance() {
		// ~111.2 km at 30 km/h = 222.4 -> 223 min -> 225.
		assertThat(EtaEstimator.etaMinutes(43.0, -80.0, 44.0, -80.0, 30)).isEqualTo(225);
	}

	@Test
	void invalidInputsReturnNullInsteadOfThrowing() {
		assertThat(EtaEstimator.etaMinutes(Double.NaN, 30)).isNull();
		assertThat(EtaEstimator.etaMinutes(-1, 30)).isNull();
		assertThat(EtaEstimator.etaMinutes(10, 0)).isNull();
		assertThat(EtaEstimator.etaMinutes(10, Double.POSITIVE_INFINITY)).isNull();
		assertThat(EtaEstimator.etaMinutes(20_000, 0.0001)).isNull();
		assertThat(EtaEstimator.etaMinutes(Double.NaN, -80.0, 44.0, -80.0, 30)).isNull();
	}

	@Test
	void trackingPropertiesRejectNonPositiveSpeed() {
		assertThat(new TrackingProperties(30).assumedSpeedKmh()).isEqualTo(30);
		assertThatThrownBy(() -> new TrackingProperties(0)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new TrackingProperties(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
	}
}
