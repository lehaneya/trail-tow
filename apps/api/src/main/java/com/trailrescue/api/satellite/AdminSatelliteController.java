package com.trailrescue.api.satellite;

import java.util.List;
import java.util.UUID;

import com.trailrescue.api.jobs.SituationType;
import com.trailrescue.api.riders.VehicleType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/admin/satellite-messages")
public class AdminSatelliteController {

	private final SatelliteMessageService satelliteMessageService;

	public AdminSatelliteController(SatelliteMessageService satelliteMessageService) {
		this.satelliteMessageService = satelliteMessageService;
	}

	@GetMapping
	public List<SatelliteMessageView> list(@RequestParam(required = false) String status,
			@RequestParam(defaultValue = "50") int limit) {
		return satelliteMessageService.list(status, limit);
	}

	@PostMapping("/{messageId}/create-job")
	public SatelliteMessageView createJob(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID messageId,
			@Valid @RequestBody CreateJobFromSatelliteMessageRequest request) {
		return satelliteMessageService.createJobFromFailedMessage(UUID.fromString(jwt.getSubject()), messageId,
				request);
	}

	public record CreateJobFromSatelliteMessageRequest(
			@NotNull Double latitude,
			@NotNull Double longitude,
			@NotNull VehicleType vehicleType,
			@NotNull SituationType situationType,
			@Size(max = 255) String notes) {
	}
}
