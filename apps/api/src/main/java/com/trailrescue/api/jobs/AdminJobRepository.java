package com.trailrescue.api.jobs;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.trailrescue.api.riders.VehicleType;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Admin/support job queries.
 */
@Repository
public class AdminJobRepository {

	private static final String AWAITING_DISPATCH = """
			(j.status = 'REQUESTED' and not exists (select 1 from dispatch_attempts a where a.job_id = j.id))""";

	private static final String SELECT = """
			select j.id, j.public_reference, j.status, j.origin, j.vehicle_type, j.situation_type, j.notes,
			       st_y(j.location::geometry) latitude, st_x(j.location::geometry) longitude,
			       j.location_accuracy_m, j.requested_at, j.accepted_at, j.en_route_at, j.arrived_at,
			       j.completed_at, j.completion_notes, j.cancellation_reason, j.operator_id,
			       o.business_name operator_name, least(ol.captured_at, ol.updated_at) operator_location_captured_at,
			       """ + AWAITING_DISPATCH + """
			 awaiting_dispatch
			from jobs j
			left join operators o on o.id = j.operator_id
			left join operator_locations ol on ol.operator_id = j.operator_id
			""";

	private final NamedParameterJdbcTemplate jdbc;

	public AdminJobRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public List<AdminJobRow> list(JobStatus status, boolean awaitingDispatchOnly, int limit) {
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("status", status == null ? null : status.name())
				.addValue("limit", limit);
		List<String> conditions = new ArrayList<>();
		if (status != null) {
			conditions.add("j.status = :status");
		}
		if (awaitingDispatchOnly) {
			conditions.add(AWAITING_DISPATCH);
		}
		String filter = conditions.isEmpty() ? "" : "where " + String.join(" and ", conditions) + "\n";
		return jdbc.query(SELECT + filter + "order by j.requested_at desc, j.id desc limit :limit", parameters,
				(rs, row) -> map(rs));
	}

	public Optional<AdminJobRow> find(UUID jobId) {
		return jdbc.query(SELECT + "where j.id = :jobId", Map.of("jobId", jobId), (rs, row) -> map(rs))
				.stream().findFirst();
	}

	public List<TimelineRow> timeline(UUID jobId) {
		return jdbc.query("""
				select from_status, to_status, actor_type, reason, created_at
				from job_status_history
				where job_id = :jobId
				order by created_at, id
				""", Map.of("jobId", jobId), (rs, row) -> new TimelineRow(
				rs.getString("from_status"),
				rs.getString("to_status"),
				rs.getString("actor_type"),
				rs.getString("reason"),
				rs.getTimestamp("created_at").toInstant()));
	}

	/**
	 * Serializes per (admin, job) and returns true when no ADMIN_JOB_VIEWED audit exists since {@code since}.
	 */
	public boolean tryRecordView(UUID adminUserId, UUID jobId, Instant since) {
		jdbc.query("select pg_advisory_xact_lock(hashtext(:key))",
				Map.of("key", "admin-job-view:" + adminUserId + ":" + jobId), (rs, row) -> null);
		Integer recent = jdbc.queryForObject("""
				select count(*) from audit_events
				where entity_type = 'JOB' and entity_id = :jobId and event_type = 'ADMIN_JOB_VIEWED'
				  and actor_id = :adminUserId and created_at >= :since
				""", new MapSqlParameterSource()
				.addValue("jobId", jobId)
				.addValue("adminUserId", adminUserId)
				.addValue("since", java.sql.Timestamp.from(since)), Integer.class);
		return recent == null || recent == 0;
	}

	public void overrideMatching(UUID jobId, VehicleType vehicleType, SituationType situationType, Instant now) {
		jdbc.update("""
				update jobs
				set vehicle_type = coalesce(:vehicleType, vehicle_type),
				    situation_type = coalesce(:situationType, situation_type),
				    updated_at = :now
				where id = :jobId
				""", new MapSqlParameterSource()
				.addValue("jobId", jobId)
				.addValue("vehicleType", vehicleType == null ? null : vehicleType.name())
				.addValue("situationType", situationType == null ? null : situationType.name())
				.addValue("now", java.sql.Timestamp.from(now)));
	}

	private static AdminJobRow map(ResultSet rs) throws SQLException {
		Number accuracy = (Number) rs.getObject("location_accuracy_m");
		return new AdminJobRow(
				rs.getObject("id", UUID.class),
				rs.getString("public_reference"),
				JobStatus.valueOf(rs.getString("status")),
				JobOrigin.valueOf(rs.getString("origin")),
				VehicleType.valueOf(rs.getString("vehicle_type")),
				SituationType.valueOf(rs.getString("situation_type")),
				rs.getString("notes"),
				rs.getDouble("latitude"),
				rs.getDouble("longitude"),
				accuracy == null ? null : accuracy.doubleValue(),
				JobRepository.instant(rs, "requested_at"),
				JobRepository.instant(rs, "accepted_at"),
				JobRepository.instant(rs, "en_route_at"),
				JobRepository.instant(rs, "arrived_at"),
				JobRepository.instant(rs, "completed_at"),
				rs.getString("completion_notes"),
				rs.getString("cancellation_reason"),
				rs.getObject("operator_id", UUID.class),
				rs.getString("operator_name"),
				JobRepository.instant(rs, "operator_location_captured_at"),
				rs.getBoolean("awaiting_dispatch"));
	}

	public record AdminJobRow(UUID jobId, String publicReference, JobStatus status, JobOrigin origin,
			VehicleType vehicleType, SituationType situationType, String notes, double latitude, double longitude,
			Double accuracyMeters, Instant requestedAt, Instant acceptedAt, Instant enRouteAt, Instant arrivedAt,
			Instant completedAt, String completionNotes, String cancellationReason, UUID operatorId,
			String operatorDisplayName, Instant operatorLocationCapturedAt, boolean awaitingDispatchConfirmation) {
	}

	public record TimelineRow(String fromStatus, String toStatus, String actorType, String reasonCode,
			Instant createdAt) {
	}
}
