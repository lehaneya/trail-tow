package com.trailrescue.api.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/**
 * QA edge cases for the provider-free ETA: antimeridian, poles, antipodes, and zero distance.
 */
class EtaEstimatorEdgeCaseTests {

	@Test
	void antimeridianCrossingUsesShortDistanceNotLongWayRound() {
		// 0.2 degrees of longitude at the equator is ~22.2 km, not ~40,000 km.
		assertThat(EtaEstimator.haversineKm(0.0, 179.9, 0.0, -179.9)).isCloseTo(22.24, within(0.1));
		assertThat(EtaEstimator.etaMinutes(0.0, 179.9, 0.0, -179.9, 30)).isEqualTo(45);
		assertThat(EtaEstimator.etaMinutes(0.0, -180.0, 0.0, 180.0, 30)).isEqualTo(5);
	}

	@Test
	void zeroDistanceAndPolesProduceMinimumEta() {
		assertThat(EtaEstimator.etaMinutes(43.45, -80.49, 43.45, -80.49, 30)).isEqualTo(5);
		// Every longitude at a pole is the same point.
		assertThat(EtaEstimator.haversineKm(90.0, 0.0, 90.0, 120.0)).isCloseTo(0.0, within(1e-6));
		assertThat(EtaEstimator.etaMinutes(90.0, 0.0, 90.0, 120.0, 30)).isEqualTo(5);
	}

	@Test
	void antipodalPointsDoNotProduceNaNAndExceedMaximum() {
		double distance = EtaEstimator.haversineKm(0.0, 0.0, 0.0, 180.0);
		assertThat(distance).isFinite().isCloseTo(Math.PI * EtaEstimator.EARTH_RADIUS_KM, within(1.0));
		assertThat(EtaEstimator.etaMinutes(0.0, 0.0, 0.0, 180.0, 30)).isNull();
	}

	@Test
	void infiniteCoordinatesReturnNull() {
		assertThat(EtaEstimator.etaMinutes(Double.POSITIVE_INFINITY, 0.0, 0.0, 0.0, 30)).isNull();
		assertThat(EtaEstimator.etaMinutes(0.0, 0.0, 0.0, Double.NEGATIVE_INFINITY, 30)).isNull();
	}
}
