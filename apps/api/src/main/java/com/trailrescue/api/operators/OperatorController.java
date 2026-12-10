package com.trailrescue.api.operators;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/operator")
public class OperatorController {

	private final OperatorService operatorService;

	public OperatorController(OperatorService operatorService) {
		this.operatorService = operatorService;
	}

	@GetMapping("/profile")
	public OperatorProfileResponse getProfile(@AuthenticationPrincipal Jwt jwt) {
		return operatorService.getProfile(userId(jwt));
	}

	@PutMapping("/profile")
	public OperatorProfileResponse updateProfile(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody UpdateOperatorProfileRequest request) {
		return operatorService.updateProfile(userId(jwt), request);
	}

	@PutMapping("/capabilities")
	public OperatorProfileResponse updateCapabilities(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody UpdateCapabilitiesRequest request) {
		return operatorService.updateCapabilities(userId(jwt), request);
	}

	@PutMapping("/availability")
	public OperatorProfileResponse updateAvailability(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody UpdateAvailabilityRequest request) {
		return operatorService.updateAvailability(userId(jwt), request.status());
	}

	private UUID userId(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}

	public record UpdateOperatorProfileRequest(
			@NotBlank @Size(max = 160) String businessName,
			@NotBlank @Size(max = 120) String contactName,
			@NotBlank @Size(max = 32) String phone,
			@NotBlank @Size(max = 16) String regionCode) {
	}

	public record UpdateCapabilitiesRequest(
			@NotEmpty Set<OperatorCapability> capabilities,
			@NotNull @Min(1) @Max(1000) Integer maxRecoveryDistanceKmFromTrailhead,
			@NotNull @Min(1) Integer baseRateCentsPerHour,
			@NotBlank @Size(min = 3, max = 3) String currency) {
	}

	public record UpdateAvailabilityRequest(@NotNull AvailabilityStatus status) {
	}

	public record ReadinessResponse(
			boolean profileComplete,
			boolean capabilitiesComplete,
			boolean approved,
			boolean paymentsReady,
			boolean serviceZoneReady,
			boolean locationReady,
			boolean readyToGoOnline,
			List<String> missingRequirements) {
	}

	public record OperatorProfileResponse(
			UUID id,
			String email,
			String businessName,
			String contactName,
			String phone,
			String regionCode,
			OperatorStatus verificationStatus,
			AvailabilityStatus availabilityStatus,
			Set<OperatorCapability> capabilities,
			Integer maxRecoveryDistanceKmFromTrailhead,
			Integer baseRateCentsPerHour,
			String currency,
			ReadinessResponse readiness) {
	}
}
