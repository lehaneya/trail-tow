package com.trailrescue.api.jobs;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.dispatch.DispatchProperties;
import com.trailrescue.api.dispatch.DispatchRepository;
import com.trailrescue.api.jobs.JobController.CreateRescueRequest;
import com.trailrescue.api.jobs.JobController.CreateRescueResponse;
import com.trailrescue.api.riders.VehicleType;
import com.trailrescue.api.satellite.SatelliteConfirmationService;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobService {

	private final JobRepository jobRepository;
	private final JobTransitionService transitionService;
	private final NamedParameterJdbcTemplate jdbc;
	private final DispatchProperties properties;
	private final DispatchRepository dispatchRepository;
	private final JobTrackingService trackingService;
	private final AuditEventRepository auditEventRepository;
	private final SatelliteConfirmationService satelliteConfirmationService;
	private final Clock clock = Clock.systemUTC();

	public JobService(JobRepository jobRepository, JobTransitionService transitionService,
			NamedParameterJdbcTemplate jdbc, DispatchProperties properties, DispatchRepository dispatchRepository,
			JobTrackingService trackingService, AuditEventRepository auditEventRepository,
			SatelliteConfirmationService satelliteConfirmationService) {
		this.jobRepository = jobRepository;
		this.transitionService = transitionService;
		this.jdbc = jdbc;
		this.properties = properties;
		this.dispatchRepository = dispatchRepository;
		this.trackingService = trackingService;
		this.auditEventRepository = auditEventRepository;
		this.satelliteConfirmationService = satelliteConfirmationService;
	}

	@Transactional
	public CreateRescueResponse create(UUID userId, UUID idempotencyKey, CreateRescueRequest request) {
		validateCoordinates(request.location().latitude(), request.location().longitude(),
				request.location().accuracyMeters());
		if (request.vehicleType() == VehicleType.OTHER || request.situationType() == SituationType.OTHER) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "AUTOMATIC_MATCHING_UNSUPPORTED",
					"OTHER is not supported for automatic dispatch.");
		}
		JobRepository.RiderVehicle vehicle = jobRepository.findOwnedVehicle(userId, request.vehicleId())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RIDER_VEHICLE_NOT_FOUND",
						"Rider vehicle was not found."));
		if (vehicle.type() != request.vehicleType()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VEHICLE_TYPE_MISMATCH",
					"vehicleType must match the selected rider vehicle.");
		}

		String notes = trimToNull(request.notes());
		String hash = hash(request.vehicleId() + "|" + request.vehicleType() + "|" + request.situationType()
				+ "|" + notes + "|" + request.location().latitude() + "|" + request.location().longitude()
				+ "|" + request.location().accuracyMeters());
		var existing = jobRepository.findByIdempotency(vehicle.riderId(), idempotencyKey);
		if (existing.isPresent()) {
			return replay(existing.get(), hash);
		}

		UUID jobId = UUID.randomUUID();
		Instant now = clock.instant();
		String reference = "TR-" + now.toString().substring(0, 10).replace("-", "") + "-"
				+ jobId.toString().substring(0, 8).toUpperCase();
		try {
			boolean inserted = jobRepository.insert(jobId, reference, vehicle.riderId(), vehicle.id(), idempotencyKey,
					hash, vehicle.type(), request.situationType(), notes, request.location().latitude(),
					request.location().longitude(), request.location().accuracyMeters(), now);
			if (!inserted) {
				return replay(jobRepository.findByIdempotency(vehicle.riderId(), idempotencyKey).orElseThrow(), hash);
			}
		}
		catch (DataIntegrityViolationException exception) {
			throw new ApiException(HttpStatus.CONFLICT, "RIDER_ACTIVE_JOB_EXISTS",
					"Rider already has an active rescue job.");
		}
		transitionService.recordCreated(jobId, JobActorType.RIDER, userId);
		dispatchRepository.createAttempt(jobId, now);
		return new CreateRescueResponse(jobId, reference, JobStatus.REQUESTED, "Looking for an operator.");
	}

	@Transactional(readOnly = true)
	public JobView activeRiderJob(UUID userId) {
		return jobRepository.findActiveForRider(userId)
				.map(trackingService::withRiderTracking)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVE_JOB_NOT_FOUND",
						"No active rider job was found."));
	}

	@Transactional(readOnly = true)
	public JobView activeOperatorJob(UUID userId) {
		return jobRepository.findActiveForOperator(userId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVE_JOB_NOT_FOUND",
						"No active operator job was found."));
	}

	@Transactional(readOnly = true)
	public JobView get(UUID userId, UUID jobId, boolean rider) {
		return rider
				? jobRepository.findForRider(jobId, userId).map(trackingService::withRiderTracking)
						.orElseThrow(JobService::jobNotFound)
				: jobRepository.findForOperator(jobId, userId).orElseThrow(JobService::jobNotFound);
	}

	@Transactional
	public JobView cancel(UUID userId, UUID jobId, boolean rider, String reason) {
		get(userId, jobId, rider);
		if (!rider && !jobRepository.operatorIsAssigned(jobId, userId)) {
			throw new ApiException(HttpStatus.FORBIDDEN, "JOB_ACCESS_DENIED",
					"Only the assigned operator may cancel this job.");
		}
		cancelJob(jobId, rider ? JobActorType.RIDER : JobActorType.OPERATOR, userId, reason);
		return get(userId, jobId, rider);
	}

	/**
	 * Shared cancellation core for rider, operator and admin. Locks the job row first (global lock order:
	 * job, then offers/attempts/operator). Same-state retries are no-ops and never release an operator twice.
	 *
	 * @return the status the job was cancelled from, or null when it was already CANCELLED (no-op retry)
	 */
	@Transactional
	public JobStatus cancelJob(UUID jobId, JobActorType actorType, UUID actorId, String reason) {
		JobRepository.LockedJob locked = jobRepository.lockJob(jobId);
		if (locked == null) {
			throw jobNotFound();
		}
		transitionService.transition(jobId, JobStatus.CANCELLED, actorType, actorId, reason, null);
		if (locked.status() == JobStatus.CANCELLED) {
			return null;
		}
		Instant now = clock.instant();
		jdbc.update("""
				update dispatch_offers set status = 'REVOKED', responded_at = :now
				where job_id = :jobId and status = 'SENT'
				""", java.util.Map.of("jobId", jobId, "now", java.sql.Timestamp.from(now)));
		jdbc.update("""
				update dispatch_attempts set status = 'CANCELLED', updated_at = :now
				where job_id = :jobId and status = 'ACTIVE'
				""", java.util.Map.of("jobId", jobId, "now", java.sql.Timestamp.from(now)));
		if (locked.operatorId() != null) {
			releaseOperator(locked.operatorId(), jobId, "JOB_CANCELLED", actorType, actorId, now);
		}
		if (JobTrackingService.TRACKED_STATUSES.contains(locked.status())) {
			// Satellite senders have no app; text them after commit (no-op for app riders).
			if (actorType == JobActorType.OPERATOR) {
				satelliteConfirmationService.sendOperatorCancelledNotice(jobId, now);
			}
			else if (actorType == JobActorType.ADMIN) {
				satelliteConfirmationService.sendRequestClosedNotice(jobId, now);
			}
		}
		return locked.status();
	}

	/**
	 * Assigned-operator progress: EN_ROUTE, ARRIVED, or COMPLETED. Assignment is checked before any lock and a
	 * non-assigned caller gets the same 404 as a missing job (no existence oracle). Same-state retries return
	 * the current view without repeating side effects. Completion stores notes and releases a BUSY operator to
	 * ONLINE in the same transaction.
	 */
	@Transactional
	public JobView progress(UUID userId, UUID jobId, JobStatus target, String completionNotes) {
		if (target != JobStatus.EN_ROUTE && target != JobStatus.ARRIVED && target != JobStatus.COMPLETED) {
			throw new IllegalArgumentException("Unsupported operator progress status " + target);
		}
		JobRepository.AssignedOperator operator = jobRepository.findAssignedOperator(jobId, userId)
				.orElseThrow(JobService::jobNotFound);
		if (!operator.approved()) {
			throw new ApiException(HttpStatus.FORBIDDEN, "OPERATOR_NOT_APPROVED",
					"Operator must be approved to update jobs.");
		}
		JobRepository.LockedJob locked = jobRepository.lockJob(jobId);
		if (locked == null) {
			throw jobNotFound();
		}
		transitionService.transition(jobId, target, JobActorType.OPERATOR, userId, progressReason(target), null);
		if (target == JobStatus.COMPLETED && locked.status() != JobStatus.COMPLETED) {
			Instant now = clock.instant();
			jobRepository.updateCompletionNotes(jobId, trimToNull(completionNotes), now);
			releaseOperator(operator.operatorId(), jobId, "JOB_COMPLETED", JobActorType.OPERATOR, userId, now);
		}
		return jobRepository.findForOperator(jobId, userId).orElseThrow(JobService::jobNotFound);
	}

	private void releaseOperator(UUID operatorId, UUID jobId, String reasonCode, JobActorType actorType,
			UUID actorId, Instant now) {
		int released = jdbc.update("""
				update operators set availability_status = 'ONLINE', updated_at = :now
				where id = :operatorId and availability_status = 'BUSY'
				""", java.util.Map.of("operatorId", operatorId, "now", java.sql.Timestamp.from(now)));
		if (released > 0) {
			auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "OPERATOR_RELEASED",
					actorType.name(), actorId, "OPERATOR", operatorId,
					java.util.Map.of("jobId", jobId.toString(), "reasonCode", reasonCode,
							"availabilityStatus", "ONLINE"), now));
		}
	}

	private static String progressReason(JobStatus target) {
		return switch (target) {
			case EN_ROUTE -> "OPERATOR_EN_ROUTE";
			case ARRIVED -> "OPERATOR_ARRIVED";
			case COMPLETED -> "OPERATOR_COMPLETED";
			default -> throw new IllegalArgumentException(target.name());
		};
	}

	private static ApiException jobNotFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Job was not found.");
	}

	private CreateRescueResponse replay(JobRepository.IdempotentJob existing, String requestHash) {
		if (!existing.requestHash().equals(requestHash)) {
			throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
					"Idempotency-Key was already used with a different request.");
		}
		return new CreateRescueResponse(existing.jobId(), existing.publicReference(), JobStatus.REQUESTED,
				"Looking for an operator.");
	}

	private void validateCoordinates(double latitude, double longitude, double accuracyMeters) {
		if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90
				|| !Double.isFinite(longitude) || longitude < -180 || longitude > 180
				|| !Double.isFinite(accuracyMeters) || accuracyMeters <= 0
				|| accuracyMeters > properties.requestMaxAccuracyMeters()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RESCUE_LOCATION",
					"Location coordinates or accuracy are invalid.");
		}
	}

	private static String trimToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	private static String hash(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
