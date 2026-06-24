package com.trailrescue.api.riders;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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

@RestController
@RequestMapping("/v1/rider")
public class RiderController {

	private final RiderService riderService;

	public RiderController(RiderService riderService) {
		this.riderService = riderService;
	}

	@GetMapping("/profile")
	public RiderProfileResponse getProfile(@AuthenticationPrincipal Jwt jwt) {
		return riderService.getProfile(UUID.fromString(jwt.getSubject()));
	}

	@PutMapping("/profile")
	public RiderProfileResponse updateProfile(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody UpdateRiderProfileRequest request) {
		return riderService.updateProfile(UUID.fromString(jwt.getSubject()), request);
	}

	@PostMapping("/vehicles")
	@ResponseStatus(HttpStatus.CREATED)
	public VehicleResponse createVehicle(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody VehicleRequest request) {
		return riderService.createVehicle(UUID.fromString(jwt.getSubject()), request);
	}

	@PutMapping("/vehicles/{vehicleId}")
	public VehicleResponse updateVehicle(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID vehicleId,
			@Valid @RequestBody VehicleRequest request) {
		return riderService.updateVehicle(UUID.fromString(jwt.getSubject()), vehicleId, request);
	}

	@DeleteMapping("/vehicles/{vehicleId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteVehicle(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID vehicleId) {
		riderService.deleteVehicle(UUID.fromString(jwt.getSubject()), vehicleId);
	}

	public record UpdateRiderProfileRequest(
			@NotBlank @Size(max = 120) String fullName,
			@Size(max = 32) String phone,
			@Size(max = 120) String emergencyContactName,
			@Size(max = 32) String emergencyContactPhone) {
	}

	public record VehicleRequest(
			@NotNull VehicleType type,
			@Size(max = 80) String make,
			@Size(max = 80) String model,
			@Min(1900) @Max(2100) Integer year,
			@Size(max = 40) String color,
			@Size(max = 500) String notes) {
	}

	public record RiderProfileResponse(
			String email,
			String fullName,
			String phone,
			String emergencyContactName,
			String emergencyContactPhone,
			List<VehicleResponse> vehicles) {
	}

	public record VehicleResponse(
			UUID id,
			VehicleType type,
			String make,
			String model,
			Integer year,
			String color,
			String notes) {
	}
}
