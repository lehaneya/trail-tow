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

	@Test
	void cancelledMessageBodyStaysUnderSmsLimit() {
		String body = SatelliteConfirmationService.cancelledMessageBody("TR-20261210-ABCDEF12");
		assertThat(body).hasSizeLessThanOrEqualTo(160).contains("TrailRescue:").contains("cancelled")
				.contains("TR-20261210-ABCDEF12");
		assertThat(SatelliteConfirmationService.cancelledMessageBody("X".repeat(200)))
				.hasSizeLessThanOrEqualTo(160).contains("SOS");
	}

	@Test
	void closedMessageBodyStaysUnderSmsLimit() {
		String body = SatelliteConfirmationService.closedMessageBody("TR-20261210-ABCDEF12");
		assertThat(body).hasSizeLessThanOrEqualTo(160).contains("dispatch closed").contains("TR-20261210-ABCDEF12")
				.contains("SOS");
		assertThat(SatelliteConfirmationService.closedMessageBody("X".repeat(200))).hasSizeLessThanOrEqualTo(160);
		assertThat(SatelliteConfirmationService.cancelledMessageBody("TR-20261210-ABCDEF12"))
				.contains("Dispatch is arranging other help").contains("TR-20261210-ABCDEF12");
	}
}
