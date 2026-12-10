package com.trailrescue.api.satellite;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "trailrescue.twilio")
public record TwilioProperties(
		String smsProvider,
		String accountSid,
		String authToken,
		String fromNumber) {
}
