package com.trailrescue.api.jobs;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.trailrescue.api.jobs.JobView.LocationView;
import com.trailrescue.api.jobs.JobView.RiderContactView;
import com.trailrescue.api.riders.VehicleType;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JobRepository {

	private static final String VIEW_SELECT = """
			select j.id, j.public_reference, j.status, j.origin, j.vehicle_id, j.vehicle_type,
			       j.situation_type, j.notes, st_y(j.location::geometry) latitude,
			       st_x(j.location::geometry) longitude, j.location_accuracy_m, j.requested_at,
			       j.accepted_at, j.operator_id, u.full_name, u.phone,
			       r.emergency_contact_name, r.emergency_contact_phone
			from jobs j
			left join riders r on r.id = j.rider_id
			left join users u on u.id = r.user_id
			""";

	private final NamedParameterJdbcTemplate jdbc;

	public JobRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<RiderVehicle> findOwnedVehicle(UUID userId, UUID vehicleId) {
		return jdbc.query("""
				select rv.id, rv.rider_id, rv.type
				from rider_vehicles rv
				join riders r on r.id = rv.rider_id
				where r.user_id = :userId and rv.id = :vehicleId
				""", Map.of("userId", userId, "vehicleId", vehicleId),
				(rs, row) -> new RiderVehicle(
						rs.getObject("id", UUID.class),
						rs.getObject("rider_id", UUID.class),
						VehicleType.valueOf(rs.getString("type"))))
				.stream().findFirst();
	}

	public Optional<IdempotentJob> findByIdempotency(UUID riderId, UUID key) {
		return jdbc.query("""
				select id, public_reference, request_hash from jobs
				where rider_id = :riderId and idempotency_key = :key
				""", Map.of("riderId", riderId, "key", key),
				(rs, row) -> new IdempotentJob(rs.getObject("id", UUID.class),
						rs.getString("public_reference"), rs.getString("request_hash")))
				.stream().findFirst();
	}

	public boolean insert(UUID id, String publicReference, UUID riderId, UUID vehicleId, UUID idempotencyKey,
			String requestHash, VehicleType vehicleType, SituationType situationType, String notes,
			double latitude, double longitude, double accuracyMeters, Instant now) {
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("id", id)
				.addValue("publicReference", publicReference)
				.addValue("riderId", riderId)
				.addValue("vehicleId", vehicleId)
				.addValue("idempotencyKey", idempotencyKey)
				.addValue("requestHash", requestHash)
				.addValue("vehicleType", vehicleType.name())
				.addValue("situationType", situationType.name())
				.addValue("notes", notes)
				.addValue("latitude", latitude)
				.addValue("longitude", longitude)
				.addValue("accuracy", accuracyMeters)
				.addValue("now", java.sql.Timestamp.from(now));
		List<UUID> inserted = jdbc.query("""
				insert into jobs (
				    id, public_reference, rider_id, vehicle_id, origin, status, location,
				    location_accuracy_m, vehicle_type, situation_type, notes, currency,
				    requested_at, created_at, updated_at, idempotency_key, request_hash
				) values (
				    :id, :publicReference, :riderId, :vehicleId, 'APP', 'REQUESTED',
				    st_setsrid(st_makepoint(:longitude, :latitude), 4326)::geography,
				    :accuracy, :vehicleType, :situationType, :notes, 'CAD',
				    :now, :now, :now, :idempotencyKey, :requestHash
				)
				on conflict (rider_id, idempotency_key)
				    where rider_id is not null and idempotency_key is not null
				do nothing
				returning id
				""", parameters, (rs, row) -> rs.getObject(1, UUID.class));
		return !inserted.isEmpty();
	}

	public JobStatus lockStatus(UUID jobId) {
		List<JobStatus> statuses = jdbc.query("select status from jobs where id = :id for update",
				Map.of("id", jobId), (rs, row) -> JobStatus.valueOf(rs.getString(1)));
		return statuses.isEmpty() ? null : statuses.getFirst();
	}

	public void updateStatus(UUID jobId, JobStatus status, UUID operatorId, String cancellationReason, Instant now) {
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("id", jobId)
				.addValue("status", status.name())
				.addValue("operatorId", operatorId)
				.addValue("cancellationReason", cancellationReason)
				.addValue("acceptedAt", status == JobStatus.ACCEPTED ? java.sql.Timestamp.from(now) : null)
				.addValue("now", java.sql.Timestamp.from(now));
		jdbc.update("""
				update jobs
				set status = :status,
				    operator_id = coalesce(:operatorId, operator_id),
				    accepted_at = coalesce(:acceptedAt, accepted_at),
				    cancellation_reason = coalesce(:cancellationReason, cancellation_reason),
				    updated_at = :now
				where id = :id
				""", parameters);
	}

	public Optional<JobView> findForRider(UUID jobId, UUID userId) {
		return queryOne(VIEW_SELECT + """
				where j.id = :jobId
				  and exists (select 1 from riders owner where owner.id = j.rider_id and owner.user_id = :userId)
				""", Map.of("jobId", jobId, "userId", userId), true);
	}

	public Optional<JobView> findForOperator(UUID jobId, UUID userId) {
		return queryOne(VIEW_SELECT + """
				where j.id = :jobId
				  and exists (
				    select 1 from operators viewer
				    where viewer.user_id = :userId
				      and (j.operator_id = viewer.id or exists (
				        select 1 from dispatch_offers offer
				        where offer.job_id = j.id and offer.operator_id = viewer.id and offer.status = 'SENT'
				      ))
				  )
				""", Map.of("jobId", jobId, "userId", userId), operatorIsAssigned(jobId, userId));
	}

	public Optional<JobView> findActiveForRider(UUID userId) {
		return queryOne(VIEW_SELECT + """
				where exists (select 1 from riders owner where owner.id = j.rider_id and owner.user_id = :userId)
				  and j.status in ('REQUESTED', 'DISPATCHING', 'OFFERED', 'ACCEPTED')
				order by j.requested_at desc limit 1
				""", Map.of("userId", userId), true);
	}

	public Optional<JobView> findActiveForOperator(UUID userId) {
		return queryOne(VIEW_SELECT + """
				join operators assigned on assigned.id = j.operator_id
				where assigned.user_id = :userId and j.status = 'ACCEPTED'
				order by j.accepted_at desc limit 1
				""", Map.of("userId", userId), true);
	}

	public boolean operatorIsAssigned(UUID jobId, UUID userId) {
		Integer count = jdbc.queryForObject("""
				select count(*) from jobs j join operators o on o.id = j.operator_id
				where j.id = :jobId and o.user_id = :userId
				""", Map.of("jobId", jobId, "userId", userId), Integer.class);
		return count != null && count > 0;
	}

	private Optional<JobView> queryOne(String sql, Map<String, ?> parameters, boolean includeContact) {
		return jdbc.query(sql, parameters, (rs, row) -> mapView(rs, includeContact)).stream().findFirst();
	}

	private JobView mapView(ResultSet rs, boolean includeContact) throws SQLException {
		UUID operatorId = rs.getObject("operator_id", UUID.class);
		Number accuracy = (Number) rs.getObject("location_accuracy_m");
		RiderContactView contact = includeContact && operatorId != null
				? new RiderContactView(rs.getString("full_name"), rs.getString("phone"),
						rs.getString("emergency_contact_name"), rs.getString("emergency_contact_phone"))
				: null;
		return new JobView(
				rs.getObject("id", UUID.class),
				rs.getString("public_reference"),
				JobStatus.valueOf(rs.getString("status")),
				JobOrigin.valueOf(rs.getString("origin")),
				rs.getObject("vehicle_id", UUID.class),
				VehicleType.valueOf(rs.getString("vehicle_type")),
				SituationType.valueOf(rs.getString("situation_type")),
				rs.getString("notes"),
				new LocationView(rs.getDouble("latitude"), rs.getDouble("longitude"),
						accuracy == null ? null : accuracy.doubleValue()),
				contact,
				rs.getTimestamp("requested_at").toInstant(),
				rs.getTimestamp("accepted_at") == null ? null : rs.getTimestamp("accepted_at").toInstant(),
				operatorId);
	}

	public record RiderVehicle(UUID id, UUID riderId, VehicleType type) {
	}

	public record IdempotentJob(UUID jobId, String publicReference, String requestHash) {
	}
}
