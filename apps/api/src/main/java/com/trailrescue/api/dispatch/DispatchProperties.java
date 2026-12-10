package com.trailrescue.api.dispatch;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("trailrescue.dispatch")
public record DispatchProperties(
		Duration offerTtl,
		Duration dispatchDeadline,
		Duration retryInterval,
		long schedulerDelay,
		Duration locationMaxAge,
		int locationMaxAccuracyMeters,
		int requestMaxAccuracyMeters) {
}
