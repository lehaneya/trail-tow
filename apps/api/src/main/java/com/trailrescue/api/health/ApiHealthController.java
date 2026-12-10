package com.trailrescue.api.health;

import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/health")
public class ApiHealthController {

	private final String applicationName;

	public ApiHealthController(@Value("${spring.application.name:trailrescue-api}") String applicationName) {
		this.applicationName = applicationName;
	}

	@GetMapping
	public HealthResponse health() {
		return new HealthResponse("UP", applicationName, Instant.now());
	}

	public record HealthResponse(String status, String service, Instant checkedAt) {
	}
}
