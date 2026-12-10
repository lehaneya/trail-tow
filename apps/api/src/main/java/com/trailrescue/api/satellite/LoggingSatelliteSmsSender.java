package com.trailrescue.api.satellite;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "trailrescue.twilio.sms-provider", havingValue = "logging", matchIfMissing = true)
public class LoggingSatelliteSmsSender implements SatelliteSmsSender {

	private static final Logger LOGGER = LoggerFactory.getLogger(LoggingSatelliteSmsSender.class);

	@Override
	public SmsSendResult send(SmsMessage message) {
		String providerMessageId = "local-" + UUID.randomUUID();
		LOGGER.info("Local satellite SMS {} to {} for job {}: {}", providerMessageId, message.to(),
				message.jobId(), message.body());
		return new SmsSendResult(providerMessageId);
	}
}
