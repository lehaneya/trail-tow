package com.trailrescue.api.dispatch;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.trailrescue.api.jobs.SituationType;
import com.trailrescue.api.operators.OperatorCapability;
import com.trailrescue.api.riders.VehicleType;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DispatchRepository {

	private static final Set<OperatorCapability> FULLY_EQUIPPED = EnumSet.of(
			OperatorCapability.RECOVER_MOTORCYCLE,
			OperatorCapability.RECOVER_ATV,
			OperatorCapability.RECOVER_UTV,
			OperatorCapability.RECOVER_FOUR_BY_FOUR,
			OperatorCapability.HAS_WINCH);

	private final NamedParameterJdbcTemplate jdbc;
	private final DispatchProperties properties;

	public DispatchRepository(NamedParameterJdbcTemplate jdbc, DispatchProperties properties) {
		this.jdbc = jdbc;
		this.properties = properties;
	}

	/**
	 * Starts automatic dispatch for a newly created job. The attempt is due immediately and escalates
	 * once {@code trailrescue.dispatch.dispatch-deadline} elapses without an accepted offer.
	 * Idempotent: a job has at most one dispatch attempt.
	 */
	public boolean createAttempt(UUID jobId, Instant now) {
		return jdbc.update("""
				insert into dispatch_attempts
				    (id, job_id, status, deadline_at, next_action_at, created_at, updated_at)
				values (:id, :jobId, 'ACTIVE', :deadline, :now, :now, :now)
				on conflict (job_id) do nothing
				""", new MapSqlParameterSource()
				.addValue("id", UUID.randomUUID())
				.addValue("jobId", jobId)
				.addValue("deadline", java.sql.Timestamp.from(now.plus(properties.dispatchDeadline())))
				.addValue("now", java.sql.Timestamp.from(now))) > 0;
	}

	public Optional<String> findAttemptStatus(UUID jobId) {
		return jdbc.query("select status from dispatch_attempts where job_id = :jobId", Map.of("jobId", jobId),
				(rs, row) -> rs.getString(1)).stream().findFirst();
	}

	public List<UUID> findDueAttemptIds(Instant now, int limit) {
		return jdbc.query("""
				select id from dispatch_attempts
				where status = 'ACTIVE' and next_action_at <= :now
				order by next_action_at, id
				limit :limit
				""", Map.of("now", java.sql.Timestamp.from(now), "limit", limit),
				(rs, row) -> rs.getObject(1, UUID.class));
	}

	/**
	 * Locks the job row owning an attempt without waiting. Returns false if the attempt is gone or the job
	 * row is currently locked by another transaction.
	 */
	public boolean tryLockJobForAttempt(UUID attemptId) {
		return !jdbc.query("""
				select j.id from jobs j
				where j.id = (select a.job_id from dispatch_attempts a where a.id = :id)
				for update skip locked
				""", Map.of("id", attemptId), (rs, row) -> rs.getObject(1, UUID.class)).isEmpty();
	}

	public Optional<Attempt> lockAttempt(UUID attemptId) {
		return jdbc.query("""
				select id, job_id, deadline_at, next_action_at
				from dispatch_attempts
				where id = :id and status = 'ACTIVE'
				for update skip locked
				""", Map.of("id", attemptId), (rs, row) -> new Attempt(
				rs.getObject("id", UUID.class),
				rs.getObject("job_id", UUID.class),
				rs.getTimestamp("deadline_at").toInstant(),
				rs.getTimestamp("next_action_at").toInstant())).stream().findFirst();
	}

	public Optional<CurrentOffer> findCurrentOfferForJob(UUID jobId) {
		return jdbc.query("""
				select id, operator_id, expires_at
				from dispatch_offers where job_id = :jobId and status = 'SENT'
				""", Map.of("jobId", jobId), (rs, row) -> new CurrentOffer(
				rs.getObject("id", UUID.class),
				rs.getObject("operator_id", UUID.class),
				rs.getTimestamp("expires_at").toInstant())).stream().findFirst();
	}

	public void expireOffer(UUID offerId, Instant now) {
		jdbc.update("""
				update dispatch_offers
				set status = 'EXPIRED', responded_at = :now
				where id = :id and status = 'SENT'
				""", Map.of("id", offerId, "now", java.sql.Timestamp.from(now)));
	}

	public Optional<Candidate> findCandidate(UUID jobId, Instant freshAfter, int maximumAccuracyMeters) {
		JobMatching matching = jdbc.query("""
				select vehicle_type, situation_type from jobs where id = :jobId
				""", Map.of("jobId", jobId), (rs, row) -> new JobMatching(
				VehicleType.valueOf(rs.getString("vehicle_type")),
				SituationType.valueOf(rs.getString("situation_type")))).stream().findFirst().orElseThrow();
		List<String> capabilities = requiredCapabilities(matching.vehicleType(), matching.situationType()).stream()
				.map(Enum::name).toList();
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("jobId", jobId)
				.addValue("freshAfter", java.sql.Timestamp.from(freshAfter))
				.addValue("maximumAccuracy", maximumAccuracyMeters)
				.addValue("capabilities", capabilities)
				.addValue("capabilityCount", capabilities.size());
		return jdbc.query("""
				select o.id,
				       round(st_distance(ol.location, j.location))::integer distance_m
				from jobs j
				join operators o on true
				join operator_locations ol on ol.operator_id = o.id
				where j.id = :jobId
				  and o.verification_status = 'APPROVED'
				  and o.stripe_charges_enabled = true
				  and o.stripe_payouts_enabled = true
				  and o.availability_status = 'ONLINE'
				  and ol.captured_at >= :freshAfter
				  and ol.accuracy_m <= :maximumAccuracy
				  and exists (
				    select 1 from operator_service_zones z
				    where z.operator_id = o.id and z.active = true
				      and st_covers(z.zone, j.location::geometry)
				  )
				  and st_dwithin(
				    ol.location, j.location,
				    (o.max_recovery_distance_km::double precision * 1000.0)
				  )
				  and (
				    select count(distinct oc.capability)
				    from operator_capabilities oc
				    where oc.operator_id = o.id and oc.capability in (:capabilities)
				  ) = :capabilityCount
				  and not exists (
				    select 1 from jobs active_job
				    where active_job.operator_id = o.id
				      and active_job.status in ('ACCEPTED', 'EN_ROUTE', 'ARRIVED')
				  )
				  and not exists (
				    select 1 from dispatch_offers active_offer
				    where active_offer.operator_id = o.id and active_offer.status = 'SENT'
				  )
				  and not exists (
				    select 1 from dispatch_offers previous_offer
				    where previous_offer.job_id = j.id and previous_offer.operator_id = o.id
				  )
				order by st_distance(ol.location, j.location), o.id::text
				limit 1
				""", parameters, (rs, row) -> new Candidate(
				rs.getObject("id", UUID.class), rs.getInt("distance_m"))).stream().findFirst();
	}

	public UUID createOffer(UUID jobId, Candidate candidate, Instant now, Instant expiresAt) {
		Integer rank = jdbc.queryForObject("""
				select count(*) + 1 from dispatch_offers where job_id = :jobId
				""", Map.of("jobId", jobId), Integer.class);
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into dispatch_offers
				    (id, job_id, operator_id, status, rank, distance_m, sent_at, expires_at)
				values (:id, :jobId, :operatorId, 'SENT', :rank, :distance, :now, :expiresAt)
				""", new MapSqlParameterSource()
				.addValue("id", id)
				.addValue("jobId", jobId)
				.addValue("operatorId", candidate.operatorId())
				.addValue("rank", rank)
				.addValue("distance", candidate.distanceMeters())
				.addValue("now", java.sql.Timestamp.from(now))
				.addValue("expiresAt", java.sql.Timestamp.from(expiresAt)));
		return id;
	}

	public void reschedule(UUID attemptId, Instant nextActionAt, Instant now) {
		jdbc.update("""
				update dispatch_attempts set next_action_at = :nextActionAt, updated_at = :now
				where id = :id and status = 'ACTIVE'
				""", Map.of("id", attemptId, "nextActionAt", java.sql.Timestamp.from(nextActionAt),
				"now", java.sql.Timestamp.from(now)));
	}

	public void completeAttempt(UUID jobId, String status, Instant now) {
		jdbc.update("""
				update dispatch_attempts set status = :status, updated_at = :now
				where job_id = :jobId and status = 'ACTIVE'
				""", Map.of("jobId", jobId, "status", status, "now", java.sql.Timestamp.from(now)));
	}

	public void createEscalation(UUID jobId, Instant now) {
		jdbc.update("""
				insert into dispatch_escalations
				    (id, job_id, escalation_type, status, created_at, satellite_message_id)
				values (:id, :jobId, 'NO_OPERATOR_AVAILABLE', 'OPEN', :now,
				    (select sm.id from satellite_messages sm where sm.job_id = :jobId order by sm.created_at limit 1))
				on conflict (job_id, escalation_type) do nothing
				""", Map.of("id", UUID.randomUUID(), "jobId", jobId, "now", java.sql.Timestamp.from(now)));
	}

	/**
	 * Capabilities an operator must hold, all of them, to be offered the job.
	 * <ul>
	 * <li>OTHER vehicle (satellite/admin jobs without safe inference): fully equipped, i.e. every
	 * MOTORCYCLE/ATV/UTV/FOUR_BY_FOUR recovery capability plus HAS_WINCH.</li>
	 * <li>OTHER, STUCK or ROLLOVER situation: the vehicle's recovery capability plus HAS_WINCH.</li>
	 * </ul>
	 */
	static Set<OperatorCapability> requiredCapabilities(VehicleType vehicleType, SituationType situationType) {
		Set<OperatorCapability> capabilities = EnumSet.noneOf(OperatorCapability.class);
		switch (vehicleType) {
			case MOTORCYCLE, DIRT_BIKE -> capabilities.add(OperatorCapability.RECOVER_MOTORCYCLE);
			case ATV -> capabilities.add(OperatorCapability.RECOVER_ATV);
			case UTV -> capabilities.add(OperatorCapability.RECOVER_UTV);
			case FOUR_BY_FOUR -> capabilities.add(OperatorCapability.RECOVER_FOUR_BY_FOUR);
			case OTHER -> capabilities.addAll(FULLY_EQUIPPED);
		}
		if (situationType == SituationType.STUCK || situationType == SituationType.ROLLOVER
				|| situationType == SituationType.OTHER) {
			capabilities.add(OperatorCapability.HAS_WINCH);
		}
		return capabilities;
	}

	public record Attempt(UUID id, UUID jobId, Instant deadlineAt, Instant nextActionAt) {
	}

	public record CurrentOffer(UUID id, UUID operatorId, Instant expiresAt) {
	}

	public record Candidate(UUID operatorId, int distanceMeters) {
	}

	private record JobMatching(VehicleType vehicleType, SituationType situationType) {
	}
}
