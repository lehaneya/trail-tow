package com.trailrescue.api.health;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ApiHealthControllerTests {

	@Test
	void healthReturnsUpStatus() {
		ApiHealthController controller = new ApiHealthController("trailrescue-api-test");

		ApiHealthController.HealthResponse response = controller.health();

		assertThat(response.status()).isEqualTo("UP");
		assertThat(response.service()).isEqualTo("trailrescue-api-test");
		assertThat(response.checkedAt()).isNotNull();
	}
}

