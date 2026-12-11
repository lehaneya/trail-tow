package com.trailrescue.api.satellite;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "trailrescue.twilio")
public record TwilioProperties(
		String smsProvider,
		String accountSid,
		String authToken,
		String fromNumber,
		@DefaultValue("5s") Duration connectTimeout,
		@DefaultValue("10s") Duration readTimeout) {

	@ConstructorBinding
	public TwilioProperties {
	}

	public TwilioProperties(String smsProvider, String accountSid, String authToken, String fromNumber) {
		this(smsProvider, accountSid, authToken, fromNumber, Duration.ofSeconds(5), Duration.ofSeconds(10));
	}
}
