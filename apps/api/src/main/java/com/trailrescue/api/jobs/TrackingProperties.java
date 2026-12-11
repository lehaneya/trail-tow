package com.trailrescue.api.jobs;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Rider tracking settings. ETA is a straight-line estimate at an assumed average speed and is always
 * reported as approximate.
 */
@ConfigurationProperties("trailrescue.tracking")
public record TrackingProperties(@DefaultValue("30") double assumedSpeedKmh) {

	public TrackingProperties {
		if (!Double.isFinite(assumedSpeedKmh) || assumedSpeedKmh <= 0) {
			throw new IllegalArgumentException("trailrescue.tracking.assumed-speed-kmh must be a positive number");
		}
	}
}
