package com.trailrescue.api.satellite;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SatelliteConfirmationServiceTests {

	@Test
	void acceptedMessageBodyStaysUnderSmsLimit() {
		String body = SatelliteConfirmationService.acceptedMessageBody(
				"TR-20260804-ABCDEF12",
				"A Very Long Recovery Business Name That Would Otherwise Overflow An Sms Message",
				"+1519555012345678901234567890");

		assertThat(body).hasSizeLessThanOrEqualTo(160);
		assertThat(body).contains("TrailRescue:");
		assertThat(body).contains("accepted");
		assertThat(body).contains("911");
		assertThat(body).contains("TR-20260804-ABCDEF12");
	}
}
