package com.trailrescue.api.jobs;

import java.util.UUID;

import com.trailrescue.api.riders.VehicleType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JobController {

	private final JobService jobService;

	public JobController(JobService jobService) {
		this.jobService = jobService;
	}

	@PostMapping("/v1/rescue-requests")
	@ResponseStatus(HttpStatus.CREATED)
	public CreateRescueResponse create(@AuthenticationPrincipal Jwt jwt,
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@Valid @RequestBody CreateRescueRequest request) {
		return jobService.create(userId(jwt), idempotencyKey, request);
	}

	@GetMapping("/v1/rider/jobs/active")
	public JobView activeRiderJob(@AuthenticationPrincipal Jwt jwt) {
		return jobService.activeRiderJob(userId(jwt));
	}

	@GetMapping("/v1/operator/jobs/active")
	public JobView activeOperatorJob(@AuthenticationPrincipal Jwt jwt) {
		return jobService.activeOperatorJob(userId(jwt));
	}

	@GetMapping("/v1/jobs/{jobId}")
	public JobView get(@AuthenticationPrincipal Jwt jwt, Authentication authentication,
			@PathVariable UUID jobId) {
		return jobService.get(userId(jwt), jobId, isRider(authentication));
	}

	@GetMapping("/v1/jobs/{jobId}/status")
	public JobStatusResponse status(@AuthenticationPrincipal Jwt jwt, Authentication authentication,
			@PathVariable UUID jobId) {
		JobView job = jobService.get(userId(jwt), jobId, isRider(authentication));
		return new JobStatusResponse(job.jobId(), job.publicReference(), job.status());
	}

	@PostMapping("/v1/jobs/{jobId}/cancel")
	public JobView cancel(@AuthenticationPrincipal Jwt jwt, Authentication authentication,
			@PathVariable UUID jobId, @Valid @RequestBody CancelJobRequest request) {
		return jobService.cancel(userId(jwt), jobId, isRider(authentication), request.reason());
	}

	@PostMapping("/v1/operator/jobs/{jobId}/en-route")
	public JobView markEnRoute(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID jobId) {
		return jobService.progress(userId(jwt), jobId, JobStatus.EN_ROUTE, null);
	}

	@PostMapping("/v1/operator/jobs/{jobId}/arrived")
	public JobView markArrived(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID jobId) {
		return jobService.progress(userId(jwt), jobId, JobStatus.ARRIVED, null);
	}

	@PostMapping("/v1/operator/jobs/{jobId}/complete")
	public JobView complete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID jobId,
			@Valid @RequestBody(required = false) CompleteJobRequest request) {
		return jobService.progress(userId(jwt), jobId, JobStatus.COMPLETED, request == null ? null : request.notes());
	}

	private static UUID userId(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}

	private static boolean isRider(Authentication authentication) {
		return authentication.getAuthorities().stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_RIDER"));
	}

	public record CreateRescueRequest(
			@NotNull UUID vehicleId,
			@NotNull VehicleType vehicleType,
			@NotNull SituationType situationType,
			@Size(max = 255) String notes,
			@NotNull @Valid RescueLocationRequest location) {
	}

	public record RescueLocationRequest(
			@NotNull Double latitude,
			@NotNull Double longitude,
			@NotNull @Positive Double accuracyMeters) {
	}

	public record CreateRescueResponse(UUID jobId, String publicReference, JobStatus status, String message) {
	}

	public record JobStatusResponse(UUID jobId, String publicReference, JobStatus status) {
	}

	public record CompleteJobRequest(@Size(max = 500) String notes) {
	}

	public record CancelJobRequest(@NotBlank @Size(max = 80) String reason) {
	}
}
