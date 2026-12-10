package com.trailrescue.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class SecurityConfigTests {

	private final SecurityConfig securityConfig = new SecurityConfig();

	@Test
	void rejectsMissingSecretOutsideDevelopmentProfiles() {
		assertThatThrownBy(() -> securityConfig.jwtSecretKey("", new MockEnvironment()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("must be provided");
	}

	@Test
	void rejectsKnownDevelopmentSecretOutsideDevelopmentProfiles() {
		assertThatThrownBy(() -> securityConfig.jwtSecretKey(
				"local-development-secret-change-before-deploying",
				new MockEnvironment()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("must not use a development default");
	}

	@Test
	void rejectsLowEntropySecretOutsideDevelopmentProfiles() {
		assertThatThrownBy(() -> securityConfig.jwtSecretKey("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
				new MockEnvironment()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("high-entropy");
	}

	@Test
	void allowsExplicitLocalProfileDevelopmentSecret() {
		MockEnvironment environment = new MockEnvironment()
				.withProperty("spring.profiles.active", "local");
		environment.setActiveProfiles("local");

		SecretKey secretKey = securityConfig.jwtSecretKey(
				"local-development-jwt-secret-for-explicit-local-profile-only",
				environment);

		assertThat(secretKey.getAlgorithm()).isEqualTo("HmacSHA256");
	}

	@Test
	void allowsStrongSecretOutsideDevelopmentProfiles() {
		SecretKey secretKey = securityConfig.jwtSecretKey(
				"uBGN2yp2YrKe3qH6L6Pv4fy2ySd4hmRfhvFrbm36vWmPEk5C",
				new MockEnvironment());

		assertThat(secretKey.getAlgorithm()).isEqualTo("HmacSHA256");
	}
}
