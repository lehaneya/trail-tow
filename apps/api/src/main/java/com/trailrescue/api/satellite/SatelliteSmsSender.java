package com.trailrescue.api.satellite;

import java.util.UUID;

public interface SatelliteSmsSender {

	SmsSendResult send(SmsMessage message);

	record SmsMessage(UUID jobId, String to, String body, String template) {
	}

	record SmsSendResult(String providerMessageId) {
	}
}
