package com.trailrescue.api.jobs;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.common.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobTransitionService {

	private static final Map<JobStatus, Set<JobStatus>> ALLOWED = allowedTransitions();

	private final JobRepository jobRepository;
	private final NamedParameterJdbcTemplate jdbc;
	private final AuditEventRepository auditEventRepository;
	private final Clock clock = Clock.systemUTC();

	public JobTransitionService(JobRepository jobRepository, NamedParameterJdbcTemplate jdbc,
			AuditEventRepository auditEventRepository) {
		this.jobRepository = jobRepository;
		this.jdbc = jdbc;
		this.auditEventRepository = auditEventRepository;
	}

	@Transactional
	public void recordCreated(UUID jobId, JobActorType actorType, UUID actorId) {
		Instant now = clock.instant();
		insertHistory(jobId, null, JobStatus.REQUESTED, actorType, actorId, null, now);
		insertAudit(jobId, "JOB_CREATED", actorType, actorId, null, JobStatus.REQUESTED, null, now);
	}

	@Transactional
	public JobStatus transition(UUID jobId, JobStatus toStatus, JobActorType actorType, UUID actorId,
			String reasonCode, UUID operatorId) {
		JobStatus fromStatus = jobRepository.lockStatus(jobId);
		if (fromStatus == null) {
			throw new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Job was not found.");
		}
		if (fromStatus == toStatus) {
			return fromStatus;
		}
		if (!ALLOWED.getOrDefault(fromStatus, Set.of()).contains(toStatus)) {
			throw new ApiException(HttpStatus.CONFLICT, "JOB_INVALID_STATE",
					"Job cannot transition from " + fromStatus + " to " + toStatus + ".");
		}

		Instant now = clock.instant();
		jobRepository.updateStatus(jobId, toStatus, operatorId,
				toStatus == JobStatus.CANCELLED ? reasonCode : null, now);
		insertHistory(jobId, fromStatus, toStatus, actorType, actorId, reasonCode, now);
		insertAudit(jobId, "JOB_STATUS_CHANGED", actorType, actorId, fromStatus, toStatus, reasonCode, now);
		return toStatus;
	}

	private void insertHistory(UUID jobId, JobStatus fromStatus, JobStatus toStatus, JobActorType actorType,
			UUID actorId, String reasonCode, Instant now) {
		jdbc.update("""
				insert into job_status_history
				    (id, job_id, from_status, to_status, actor_type, actor_id, reason, created_at)
				values (:id, :jobId, :fromStatus, :toStatus, :actorType, :actorId, :reason, :now)
				""", new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
				.addValue("id", UUID.randomUUID())
				.addValue("jobId", jobId)
				.addValue("fromStatus", fromStatus == null ? null : fromStatus.name())
				.addValue("toStatus", toStatus.name())
				.addValue("actorType", actorType.name())
				.addValue("actorId", actorId)
				.addValue("reason", reasonCode)
				.addValue("now", java.sql.Timestamp.from(now)));
	}

	private void insertAudit(UUID jobId, String eventType, JobActorType actorType, UUID actorId,
			JobStatus fromStatus, JobStatus toStatus, String reasonCode, Instant now) {
		Map<String, Object> metadata = new java.util.LinkedHashMap<>();
		if (fromStatus != null) {
			metadata.put("fromStatus", fromStatus.name());
		}
		metadata.put("toStatus", toStatus.name());
		if (reasonCode != null) {
			metadata.put("reasonCode", reasonCode);
		}
		auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), eventType, actorType.name(), actorId,
				"JOB", jobId, metadata, now));
	}

	private static Map<JobStatus, Set<JobStatus>> allowedTransitions() {
		Map<JobStatus, Set<JobStatus>> transitions = new EnumMap<>(JobStatus.class);
		transitions.put(JobStatus.REQUESTED, Set.of(JobStatus.DISPATCHING, JobStatus.CANCELLED));
		transitions.put(JobStatus.DISPATCHING,
				Set.of(JobStatus.OFFERED, JobStatus.NO_OPERATOR_AVAILABLE, JobStatus.CANCELLED));
		transitions.put(JobStatus.OFFERED,
				Set.of(JobStatus.ACCEPTED, JobStatus.DISPATCHING, JobStatus.NO_OPERATOR_AVAILABLE,
						JobStatus.CANCELLED));
		transitions.put(JobStatus.ACCEPTED,
				Set.of(JobStatus.EN_ROUTE, JobStatus.ARRIVED, JobStatus.CANCELLED));
		transitions.put(JobStatus.EN_ROUTE, Set.of(JobStatus.ARRIVED, JobStatus.CANCELLED));
		transitions.put(JobStatus.ARRIVED, Set.of(JobStatus.COMPLETED, JobStatus.CANCELLED));
		transitions.put(JobStatus.NO_OPERATOR_AVAILABLE, Set.of(JobStatus.CANCELLED));
		return transitions;
	}
}
