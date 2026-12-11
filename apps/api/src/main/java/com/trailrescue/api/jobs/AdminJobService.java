package com.trailrescue.api.jobs;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.dispatch.DispatchRepository;
import com.trailrescue.api.jobs.AdminJobController.AdminJobDetail;
import com.trailrescue.api.jobs.AdminJobController.AdminJobSummary;
import com.trailrescue.api.jobs.AdminJobController.AssignedOperator;
import com.trailrescue.api.jobs.AdminJobController.OperatorLocationFreshness;
import com.trailrescue.api.jobs.AdminJobController.TimelineEntry;
import com.trailrescue.api.jobs.AdminJobRepository.AdminJobRow;
import com.trailrescue.api.jobs.JobView.LocationView;
import com.trailrescue.api.riders.VehicleType;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin/support job visibility, dispatch confirmation for unverified (satellite/admin-created) jobs, and
 * audited admin cancellation.
 */
@Service
public class AdminJobService {

	static final int MAX_LIMIT = 200;
	static final java.time.Duration VIEW_AUDIT_WINDOW = java.time.Duration.ofMinutes(10);

	private final AdminJobRepository repository;
	private final JobRepository jobRepository;
	private final JobService jobService;
	private final JobTrackingService trackingService;
	private final DispatchRepository dispatchRepository;
	private final AuditEventRepository auditEventRepository;
	private final Clock clock = Clock.systemUTC();

	public AdminJobService(AdminJobRepository repository, JobRepository jobRepository, JobService jobService,
			JobTrackingService trackingService, DispatchRepository dispatchRepository,
			AuditEventRepository auditEventRepository) {
		this.repository = repository;
		this.jobRepository = jobRepository;
		this.jobService = jobService;
		this.trackingService = trackingService;
		this.dispatchRepository = dispatchRepository;
		this.auditEventRepository = auditEventRepository;
	}

	@Transactional(readOnly = true)
	public List<AdminJobSummary> list(JobStatus status, boolean awaitingDispatchOnly, int limit) {
		return repository.list(status, awaitingDispatchOnly, Math.min(Math.max(limit, 1), MAX_LIMIT)).stream()
				.map(AdminJobService::summary)
				.toList();
	}

	/**
	 * Records ADMIN_JOB_VIEWED at most once per (admin, job) per {@link #VIEW_AUDIT_WINDOW}, decided server-side.
	 */
	@Transactional
	public AdminJobDetail view(UUID adminUserId, UUID jobId) {
		AdminJobDetail detail = detail(jobId);
		Instant now = clock.instant();
		if (!repository.tryRecordView(adminUserId, jobId, now.minus(VIEW_AUDIT_WINDOW))) {
			return detail;
		}
		audit("ADMIN_JOB_VIEWED", adminUserId, jobId, Map.of());
		return detail;
	}

	/**
	 * Confirms dispatch of a job that was created without automatic dispatch (satellite SMS or admin
	 * manual create). Allowed only while REQUESTED with no dispatch attempt; a repeat call while the attempt is
	 * ACTIVE is an idempotent 200 that changes nothing.
	 */
	@Transactional
	public AdminJobDetail confirmDispatch(UUID adminUserId, UUID jobId, VehicleType vehicleType,
			SituationType situationType) {
		JobRepository.LockedJob locked = jobRepository.lockJob(jobId);
		if (locked == null) {
			throw notFound();
		}
		var attemptStatus = dispatchRepository.findAttemptStatus(jobId);
		if (attemptStatus.isPresent()) {
			if ("ACTIVE".equals(attemptStatus.get())) {
				AdminJobRow current = repository.find(jobId).orElseThrow(AdminJobService::notFound);
				if ((vehicleType != null && vehicleType != current.vehicleType())
						|| (situationType != null && situationType != current.situationType())) {
					throw invalidState("Job was already dispatched with different attributes.");
				}
				return detail(jobId);
			}
			throw invalidState("Job dispatch has already finished.");
		}
		if (locked.status() != JobStatus.REQUESTED) {
			throw invalidState("Only REQUESTED jobs can be dispatched.");
		}
		Instant now = clock.instant();
		repository.overrideMatching(jobId, vehicleType, situationType, now);
		dispatchRepository.createAttempt(jobId, now);
		AdminJobRow row = repository.find(jobId).orElseThrow(AdminJobService::notFound);
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("vehicleType", row.vehicleType().name());
		metadata.put("situationType", row.situationType().name());
		metadata.put("origin", row.origin().name());
		audit("ADMIN_DISPATCH_CONFIRMED", adminUserId, jobId, metadata);
		return detail(jobId);
	}

	@Transactional
	public AdminJobDetail cancel(UUID adminUserId, UUID jobId, String reason) {
		JobStatus previous = jobService.cancelJob(jobId, JobActorType.ADMIN, adminUserId, reason);
		if (previous != null) {
			audit("ADMIN_JOB_CANCELLED", adminUserId, jobId,
					Map.of("fromStatus", previous.name(), "reasonCode", reason));
		}
		return detail(jobId);
	}

	private AdminJobDetail detail(UUID jobId) {
		AdminJobRow row = repository.find(jobId).orElseThrow(AdminJobService::notFound);
		Instant now = clock.instant();
		OperatorLocationFreshness freshness = row.operatorId() == null || row.operatorLocationCapturedAt() == null
				? null
				: new OperatorLocationFreshness(row.operatorLocationCapturedAt(),
						trackingService.isStale(row.operatorLocationCapturedAt(), now));
		List<TimelineEntry> timeline = repository.timeline(jobId).stream()
				.map(entry -> new TimelineEntry(entry.fromStatus(), entry.toStatus(), entry.actorType(),
						entry.reasonCode(), entry.createdAt()))
				.toList();
		return new AdminJobDetail(row.jobId(), row.publicReference(), row.status(), row.origin(), row.vehicleType(),
				row.situationType(), row.notes(),
				new LocationView(row.latitude(), row.longitude(), row.accuracyMeters()),
				row.requestedAt(), row.acceptedAt(), row.enRouteAt(), row.arrivedAt(), row.completedAt(),
				row.completionNotes(), row.cancellationReason(), operator(row), freshness,
				row.awaitingDispatchConfirmation(), timeline);
	}

	private static AdminJobSummary summary(AdminJobRow row) {
		return new AdminJobSummary(row.jobId(), row.publicReference(), row.status(), row.origin(),
				row.vehicleType(), row.situationType(), row.requestedAt(), row.acceptedAt(), row.enRouteAt(),
				row.arrivedAt(), row.completedAt(), operator(row), row.awaitingDispatchConfirmation());
	}

	private static AssignedOperator operator(AdminJobRow row) {
		return row.operatorId() == null ? null : new AssignedOperator(row.operatorId(), row.operatorDisplayName());
	}

	private void audit(String eventType, UUID adminUserId, UUID jobId, Map<String, Object> metadata) {
		auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), eventType, JobActorType.ADMIN.name(),
				adminUserId, "JOB", jobId, metadata, clock.instant()));
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Job was not found.");
	}

	private static ApiException invalidState(String message) {
		return new ApiException(HttpStatus.CONFLICT, "JOB_INVALID_STATE", message);
	}
}
