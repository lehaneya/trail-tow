package com.trailrescue.api.satellite;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SatelliteCoordinateParserTests {

	private final SatelliteCoordinateParser parser = new SatelliteCoordinateParser();

	@Test
	void parsesMapUrlAndDecimalPairFixtures() {
		var fromUrl = parser.parse("SOS https://maps.example.test/?lat=43.4516&lon=-80.4925").orElseThrow();
		assertThat(fromUrl.latitude()).isEqualTo(43.4516);
		assertThat(fromUrl.longitude()).isEqualTo(-80.4925);
		assertThat(fromUrl.confidence()).isEqualTo(0.95);

		var fromText = parser.parse("TrailRescue needed at 43.4516, -80.4925 near north gate.").orElseThrow();
		assertThat(fromText.latitude()).isEqualTo(43.4516);
		assertThat(fromText.longitude()).isEqualTo(-80.4925);
		assertThat(fromText.source()).isEqualTo("DECIMAL_PAIR");
	}

	@Test
	void parsesDirectionalCoordinatesAndRejectsInvalidCoordinates() {
		var parsed = parser.parse("N 43.4516 W 80.4925").orElseThrow();
		assertThat(parsed.latitude()).isEqualTo(43.4516);
		assertThat(parsed.longitude()).isEqualTo(-80.4925);

		assertThat(parser.parse("Coordinates 143.4516, -280.4925")).isEmpty();
		assertThat(parser.parse("Battery low, no location attached")).isEmpty();
	}
}
