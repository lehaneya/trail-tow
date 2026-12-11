package com.trailrescue.api.operators;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/v1/operator")
public class OperatorDispatchController {

	private final OperatorDispatchService service;

	public OperatorDispatchController(OperatorDispatchService service) {
		this.service = service;
	}

	@GetMapping("/service-zones")
	public List<ServiceZoneResponse> listZones(@AuthenticationPrincipal Jwt jwt) {
		return service.listZones(userId(jwt));
	}

	@PostMapping("/service-zones")
	@ResponseStatus(HttpStatus.CREATED)
	public ServiceZoneResponse createZone(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody ServiceZoneRequest request) {
		return service.createZone(userId(jwt), request);
	}

	@PutMapping("/service-zones/{zoneId}")
	public ServiceZoneResponse updateZone(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID zoneId,
			@Valid @RequestBody ServiceZoneRequest request) {
		return service.updateZone(userId(jwt), zoneId, request);
	}

	@DeleteMapping("/service-zones/{zoneId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteZone(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID zoneId) {
		service.deleteZone(userId(jwt), zoneId);
	}

	@PutMapping("/location")
	public LocationResponse updateLocation(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody LocationRequest request) {
		return service.updateLocation(userId(jwt), request);
	}

	private static UUID userId(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}

	public record ServiceZoneRequest(
			@NotBlank @Size(max = 120) String name,
			@NotNull JsonNode geoJson,
			Boolean active) {
	}

	public record ServiceZoneResponse(UUID id, String name, JsonNode geoJson, boolean active) {
	}

	public record LocationRequest(
			@NotNull Double latitude,
			@NotNull Double longitude,
			@NotNull @Positive Double accuracyMeters,
			@NotNull Instant capturedAt) {
	}

	public record LocationResponse(double latitude, double longitude, double accuracyMeters, Instant capturedAt,
			boolean applied) {
	}
}
