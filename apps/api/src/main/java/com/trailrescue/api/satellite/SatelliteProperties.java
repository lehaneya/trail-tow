package com.trailrescue.api.satellite;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Inbound satellite SMS abuse limits, applied per sender. Messages over a limit are still stored for
 * admin review but do not create a job.
 */
@ConfigurationProperties("trailrescue.satellite")
public record SatelliteProperties(
		@DefaultValue("1") int maxOpenJobsPerSender,
		@DefaultValue("10") int maxMessagesPerSenderPerHour) {

	public SatelliteProperties {
		if (maxOpenJobsPerSender < 1 || maxMessagesPerSenderPerHour < 1) {
			throw new IllegalArgumentException("trailrescue.satellite limits must be at least 1");
		}
	}
}
