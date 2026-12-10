package com.trailrescue.api.satellite;

import java.time.Instant;
import java.util.UUID;

public record SatelliteMessageView(
		UUID id,
		String provider,
		String providerMessageId,
		String sender,
		String recipient,
		String rawBody,
		String parseStatus,
		String parseError,
		Location parsedLocation,
		Double parseConfidence,
		UUID jobId,
		Instant createdAt) {

	public record Location(double latitude, double longitude) {
	}
}
