package com.trailrescue.api.jobs;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.trailrescue.api.jobs.JobView.LocationView;
import com.trailrescue.api.riders.VehicleType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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

/**
 * Admin/support job endpoints. ADMIN role is enforced for /v1/admin/** in SecurityConfig.
 */
@RestController
@RequestMapping("/v1/admin/jobs")
public class AdminJobController {

	static final int DEFAULT_LIMIT = 50;

	private final AdminJobService service;

	public AdminJobController(AdminJobService service) {
		this.service = service;
	}

	@GetMapping
	public List<AdminJobSummary> list(@RequestParam(required = false) JobStatus status,
			@RequestParam(defaultValue = "false") boolean awaitingDispatch,
			@RequestParam(defaultValue = "" + DEFAULT_LIMIT) int limit) {
		return service.list(status, awaitingDispatch, limit);
	}

	@GetMapping("/{jobId}")
	public AdminJobDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID jobId) {
		return service.view(userId(jwt), jobId);
	}

	@PostMapping("/{jobId}/dispatch")
	public AdminJobDetail dispatch(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID jobId,
			@RequestBody(required = false) DispatchConfirmationRequest request) {
		return service.confirmDispatch(userId(jwt), jobId, request == null ? null : request.vehicleType(),
				request == null ? null : request.situationType());
	}

	@PostMapping("/{jobId}/cancel")
	public AdminJobDetail cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID jobId,
			@Valid @RequestBody AdminCancelRequest request) {
		return service.cancel(userId(jwt), jobId, request.reason());
	}

	private static UUID userId(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}

	public record DispatchConfirmationRequest(VehicleType vehicleType, SituationType situationType) {
	}

	public record AdminCancelRequest(@NotBlank @Size(max = 80) String reason) {
	}

	public record AdminJobSummary(UUID jobId, String publicReference, JobStatus status, JobOrigin origin,
			VehicleType vehicleType, SituationType situationType, Instant requestedAt, Instant acceptedAt,
			Instant enRouteAt, Instant arrivedAt, Instant completedAt, AssignedOperator operator,
			boolean awaitingDispatchConfirmation) {
	}

	public record AdminJobDetail(UUID jobId, String publicReference, JobStatus status, JobOrigin origin,
			VehicleType vehicleType, SituationType situationType, String notes, LocationView location,
			Instant requestedAt, Instant acceptedAt, Instant enRouteAt, Instant arrivedAt, Instant completedAt,
			String completionNotes, String cancellationReason, AssignedOperator operator,
			OperatorLocationFreshness operatorLocation, boolean awaitingDispatchConfirmation,
			List<TimelineEntry> timeline) {
	}

	public record AssignedOperator(UUID operatorId, String displayName) {
	}

	public record OperatorLocationFreshness(Instant capturedAt, boolean stale) {
	}

	public record TimelineEntry(String fromStatus, String toStatus, String actorType, String reasonCode,
			Instant createdAt) {
	}
}
