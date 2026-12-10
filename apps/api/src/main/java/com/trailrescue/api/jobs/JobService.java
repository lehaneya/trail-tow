package com.trailrescue.api.jobs;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.dispatch.DispatchProperties;
import com.trailrescue.api.jobs.JobController.CreateRescueRequest;
import com.trailrescue.api.jobs.JobController.CreateRescueResponse;
import com.trailrescue.api.riders.VehicleType;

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
	private final Clock clock = Clock.systemUTC();

	public JobService(JobRepository jobRepository, JobTransitionService transitionService,
			NamedParameterJdbcTemplate jdbc, DispatchProperties properties) {
		this.jobRepository = jobRepository;
		this.transitionService = transitionService;
		this.jdbc = jdbc;
		this.properties = properties;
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
		jdbc.update("""
				insert into dispatch_attempts
				    (id, job_id, status, deadline_at, next_action_at, created_at, updated_at)
				values (:id, :jobId, 'ACTIVE', :deadline, :now, :now, :now)
				""", new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
				.addValue("id", UUID.randomUUID())
				.addValue("jobId", jobId)
				.addValue("deadline", java.sql.Timestamp.from(now.plus(properties.dispatchDeadline())))
				.addValue("now", java.sql.Timestamp.from(now)));
		return new CreateRescueResponse(jobId, reference, JobStatus.REQUESTED, "Looking for an operator.");
	}

	@Transactional(readOnly = true)
	public JobView activeRiderJob(UUID userId) {
		return jobRepository.findActiveForRider(userId)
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
		return (rider ? jobRepository.findForRider(jobId, userId) : jobRepository.findForOperator(jobId, userId))
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Job was not found."));
	}

	@Transactional
	public JobView cancel(UUID userId, UUID jobId, boolean rider, String reason) {
		JobView visible = get(userId, jobId, rider);
		if (!rider && !jobRepository.operatorIsAssigned(jobId, userId)) {
			throw new ApiException(HttpStatus.FORBIDDEN, "JOB_ACCESS_DENIED",
					"Only the assigned operator may cancel this job.");
		}
		transitionService.transition(jobId, JobStatus.CANCELLED,
				rider ? JobActorType.RIDER : JobActorType.OPERATOR, userId, reason, null);
		Instant now = clock.instant();
		jdbc.update("""
				update dispatch_offers set status = 'REVOKED', responded_at = :now
				where job_id = :jobId and status = 'SENT'
				""", java.util.Map.of("jobId", jobId, "now", java.sql.Timestamp.from(now)));
		jdbc.update("""
				update dispatch_attempts set status = 'CANCELLED', updated_at = :now
				where job_id = :jobId and status = 'ACTIVE'
				""", java.util.Map.of("jobId", jobId, "now", java.sql.Timestamp.from(now)));
		if (visible.operatorId() != null) {
			jdbc.update("""
					update operators set availability_status = 'ONLINE', updated_at = :now
					where id = :operatorId and availability_status = 'BUSY'
					""", java.util.Map.of("operatorId", visible.operatorId(),
					"now", java.sql.Timestamp.from(now)));
		}
		return get(userId, jobId, rider);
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
