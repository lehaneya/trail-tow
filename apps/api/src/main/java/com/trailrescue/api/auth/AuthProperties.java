package com.trailrescue.api.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("trailrescue.auth")
public record AuthProperties(
		String issuer,
		String jwtSecret,
		Duration accessTokenTtl,
		Duration refreshTokenTtl) {
}
