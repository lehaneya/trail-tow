package com.trailrescue.api.satellite;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.trailrescue.api.jobs.JobOrigin;
import com.trailrescue.api.jobs.JobStatus;
import com.trailrescue.api.jobs.SituationType;
import com.trailrescue.api.riders.VehicleType;
import com.trailrescue.api.satellite.SatelliteCoordinateParser.ParsedCoordinate;
import com.trailrescue.api.satellite.SatelliteMessageView.Location;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SatelliteMessageRepository {

	private static final String MESSAGE_SELECT = """
			select id, provider, provider_message_id, sender, recipient, raw_body, parse_status,
			       parse_error, st_y(parsed_location::geometry) latitude,
			       st_x(parsed_location::geometry) longitude, parse_confidence, job_id, created_at
			from satellite_messages
			""";

	private final NamedParameterJdbcTemplate jdbc;

	public SatelliteMessageRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<SatelliteMessageView> findByProviderMessageId(String provider, String providerMessageId) {
		if (providerMessageId == null || providerMessageId.isBlank()) {
			return Optional.empty();
		}
		return queryOne(MESSAGE_SELECT + """
				where provider = :provider and provider_message_id = :providerMessageId
				""", Map.of("provider", provider, "providerMessageId", providerMessageId));
	}

	public Optional<SatelliteMessageView> find(UUID messageId) {
		return queryOne(MESSAGE_SELECT + "where id = :id", Map.of("id", messageId));
	}

	public List<SatelliteMessageView> list(String status, int limit) {
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("status", status)
				.addValue("limit", limit);
		String filter = status == null || status.isBlank() ? "" : "where parse_status = :status\n";
		return jdbc.query(MESSAGE_SELECT + filter + "order by created_at desc, id desc limit :limit",
				parameters, (rs, row) -> mapMessage(rs));
	}

	/**
	 * Transaction-scoped advisory lock keyed by sender, serializing intake limit checks for one sender.
	 */
	public void lockSender(String sender) {
		jdbc.query("select pg_advisory_xact_lock(hashtext(:key))", Map.of("key", "satellite-sender:" + sender),
				(rs, row) -> null);
	}

	public int countOpenJobsForSender(String sender) {
		Integer count = jdbc.queryForObject("""
				select count(distinct j.id)
				from satellite_messages sm
				join jobs j on j.id = sm.job_id
				where sm.sender = :sender
				  and j.status in ('REQUESTED', 'DISPATCHING', 'OFFERED', 'ACCEPTED', 'EN_ROUTE', 'ARRIVED',
				                   'NO_OPERATOR_AVAILABLE', 'MANUAL_DISPATCH')
				""", Map.of("sender", sender), Integer.class);
		return count == null ? 0 : count;
	}

	public int countMessagesFromSenderSince(String sender, Instant since) {
		Integer count = jdbc.queryForObject("""
				select count(*) from satellite_messages where sender = :sender and created_at >= :since
				""", Map.of("sender", sender, "since", java.sql.Timestamp.from(since)), Integer.class);
		return count == null ? 0 : count;
	}

	public Optional<String> findJobStatus(UUID jobId) {
		return jdbc.query("select status from jobs where id = :id", Map.of("id", jobId),
				(rs, row) -> rs.getString(1)).stream().findFirst();
	}

	public UUID insertMessage(String provider, String providerMessageId, String sender, String recipient,
			String rawBody, String rawPayloadJson, ParsedCoordinate coordinate, String parseStatus,
			String parseError, Instant now) {
		UUID id = UUID.randomUUID();
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("id", id)
				.addValue("provider", provider)
				.addValue("providerMessageId", providerMessageId)
				.addValue("sender", sender)
				.addValue("recipient", recipient)
				.addValue("rawBody", rawBody)
				.addValue("rawPayload", rawPayloadJson)
				.addValue("parseStatus", parseStatus)
				.addValue("parseError", parseError)
				.addValue("latitude", coordinate == null ? null : coordinate.latitude())
				.addValue("longitude", coordinate == null ? null : coordinate.longitude())
				.addValue("parseConfidence", coordinate == null ? null : coordinate.confidence())
				.addValue("now", java.sql.Timestamp.from(now));
		List<UUID> inserted = jdbc.query("""
				insert into satellite_messages (
				    id, provider, provider_message_id, sender, recipient, raw_body, raw_payload,
				    parse_status, parse_error, parsed_location, parse_confidence, parsed_at, created_at
				) values (
				    :id, :provider, :providerMessageId, :sender, :recipient, :rawBody,
				    cast(:rawPayload as jsonb), :parseStatus, :parseError,
				    case when cast(:latitude as double precision) is null then null else
				        st_setsrid(st_makepoint(cast(:longitude as double precision),
				        cast(:latitude as double precision)), 4326)::geography
				    end,
				    :parseConfidence,
				    case when cast(:latitude as double precision) is null then null else cast(:now as timestamptz) end,
				    :now
				)
				on conflict (provider, provider_message_id)
				    where provider_message_id is not null
				do nothing
				returning id
				""", parameters, (rs, row) -> rs.getObject(1, UUID.class));
		return inserted.isEmpty()
				? findByProviderMessageId(provider, providerMessageId).orElseThrow().id()
				: inserted.getFirst();
	}

	public UUID insertJob(JobOrigin origin, VehicleType vehicleType, SituationType situationType, String notes,
			double latitude, double longitude, Instant now) {
		UUID jobId = UUID.randomUUID();
		String reference = "TR-" + now.toString().substring(0, 10).replace("-", "") + "-"
				+ jobId.toString().substring(0, 8).toUpperCase();
		jdbc.update("""
				insert into jobs (
				    id, public_reference, origin, status, location, location_accuracy_m,
				    vehicle_type, situation_type, notes, currency, requested_at, created_at, updated_at
				) values (
				    :id, :reference, :origin, :status,
				    st_setsrid(st_makepoint(:longitude, :latitude), 4326)::geography,
				    null, :vehicleType, :situationType, :notes, 'CAD', :now, :now, :now
				)
				""", new MapSqlParameterSource()
				.addValue("id", jobId)
				.addValue("reference", reference)
				.addValue("origin", origin.name())
				.addValue("status", JobStatus.REQUESTED.name())
				.addValue("longitude", longitude)
				.addValue("latitude", latitude)
				.addValue("vehicleType", vehicleType.name())
				.addValue("situationType", situationType.name())
				.addValue("notes", notes)
				.addValue("now", java.sql.Timestamp.from(now)));
		return jobId;
	}

	/**
	 * Links the message to a job only if it is still linked to {@code expectedJobId} (null for unlinked), so
	 * concurrent create/recreate requests cannot both succeed.
	 */
	public boolean attachJob(UUID messageId, UUID expectedJobId, UUID jobId, ParsedCoordinate coordinate,
			String status, Instant now) {
		return jdbc.update("""
				update satellite_messages
				set job_id = :jobId,
				    parse_status = :status,
				    parse_error = null,
				    parsed_location = st_setsrid(st_makepoint(:longitude, :latitude), 4326)::geography,
				    parse_confidence = :confidence,
				    parsed_at = :now
				where id = :messageId and job_id is not distinct from cast(:expectedJobId as uuid)
				""", new MapSqlParameterSource()
				.addValue("messageId", messageId)
				.addValue("expectedJobId", expectedJobId)
				.addValue("jobId", jobId)
				.addValue("status", status)
				.addValue("longitude", coordinate.longitude())
				.addValue("latitude", coordinate.latitude())
				.addValue("confidence", coordinate.confidence())
				.addValue("now", java.sql.Timestamp.from(now))) > 0;
	}

	private Optional<SatelliteMessageView> queryOne(String sql, Map<String, ?> parameters) {
		return jdbc.query(sql, parameters, (rs, row) -> mapMessage(rs)).stream().findFirst();
	}

	private SatelliteMessageView mapMessage(ResultSet rs) throws SQLException {
		Number latitude = (Number) rs.getObject("latitude");
		Number longitude = (Number) rs.getObject("longitude");
		Number confidence = (Number) rs.getObject("parse_confidence");
		return new SatelliteMessageView(
				rs.getObject("id", UUID.class),
				rs.getString("provider"),
				rs.getString("provider_message_id"),
				rs.getString("sender"),
				rs.getString("recipient"),
				rs.getString("raw_body"),
				rs.getString("parse_status"),
				rs.getString("parse_error"),
				latitude == null || longitude == null ? null
						: new Location(latitude.doubleValue(), longitude.doubleValue()),
				confidence == null ? null : confidence.doubleValue(),
				rs.getObject("job_id", UUID.class),
				rs.getTimestamp("created_at").toInstant());
	}
}
