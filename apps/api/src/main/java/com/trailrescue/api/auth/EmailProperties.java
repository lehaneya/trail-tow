package com.trailrescue.api.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("trailrescue.email")
public record EmailProperties(
		String provider,
		String postmarkServerToken,
		String from,
		String passwordResetUrl,
		String messageStream) {
}
