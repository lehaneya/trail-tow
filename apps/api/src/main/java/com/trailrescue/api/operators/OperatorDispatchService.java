package com.trailrescue.api.operators;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.dispatch.DispatchProperties;
import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.operators.OperatorDispatchController.LocationRequest;
import com.trailrescue.api.operators.OperatorDispatchController.LocationResponse;
import com.trailrescue.api.operators.OperatorDispatchController.ServiceZoneRequest;
import com.trailrescue.api.operators.OperatorDispatchController.ServiceZoneResponse;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class OperatorDispatchService {

	private final OperatorRepository operatorRepository;
	private final NamedParameterJdbcTemplate jdbc;
	private final DispatchProperties properties;
	private final ObjectMapper objectMapper;
	private final AuditEventRepository auditEventRepository;
	private final Clock clock = Clock.systemUTC();

	public OperatorDispatchService(OperatorRepository operatorRepository, NamedParameterJdbcTemplate jdbc,
			DispatchProperties properties, ObjectMapper objectMapper,
			AuditEventRepository auditEventRepository) {
		this.operatorRepository = operatorRepository;
		this.jdbc = jdbc;
		this.properties = properties;
		this.objectMapper = objectMapper;
		this.auditEventRepository = auditEventRepository;
	}

	@Transactional(readOnly = true)
	public List<ServiceZoneResponse> listZones(UUID userId) {
		UUID operatorId = operatorId(userId);
		return jdbc.query("""
				select id, name, active, st_asgeojson(zone)::jsonb::text geo_json
				from operator_service_zones where operator_id = :operatorId
				order by created_at, id
				""", Map.of("operatorId", operatorId), (rs, row) -> new ServiceZoneResponse(
				rs.getObject("id", UUID.class), rs.getString("name"), objectMapper.readTree(rs.getString("geo_json")),
				rs.getBoolean("active")));
	}

	@Transactional
	public ServiceZoneResponse createZone(UUID userId, ServiceZoneRequest request) {
		UUID operatorId = operatorId(userId);
		UUID zoneId = UUID.randomUUID();
		ServiceZoneResponse response = saveZone(zoneId, operatorId, request, false);
		auditZone("OPERATOR_SERVICE_ZONE_CREATED", userId, zoneId, response.active());
		return response;
	}

	@Transactional
	public ServiceZoneResponse updateZone(UUID userId, UUID zoneId, ServiceZoneRequest request) {
		ServiceZoneResponse response = saveZone(zoneId, operatorId(userId), request, true);
		auditZone("OPERATOR_SERVICE_ZONE_UPDATED", userId, zoneId, response.active());
		return response;
	}

	@Transactional
	public void deleteZone(UUID userId, UUID zoneId) {
		int deleted = jdbc.update("""
				delete from operator_service_zones where id = :id and operator_id = :operatorId
				""", Map.of("id", zoneId, "operatorId", operatorId(userId)));
		if (deleted == 0) {
			throw zoneNotFound();
		}
		auditZone("OPERATOR_SERVICE_ZONE_DELETED", userId, zoneId, false);
	}

	@Transactional
	public LocationResponse updateLocation(UUID userId, LocationRequest request) {
		validateLocation(request);
		UUID operatorId = operatorId(userId);
		Instant now = clock.instant();
		if (request.capturedAt().isAfter(now.plusSeconds(60))
				|| request.capturedAt().isBefore(now.minus(properties.locationMaxAge().multipliedBy(6)))) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OPERATOR_LOCATION",
					"capturedAt is outside the accepted range.");
		}
		int applied = jdbc.update("""
				insert into operator_locations
				    (operator_id, location, accuracy_m, captured_at, updated_at)
				values (
				    :operatorId, st_setsrid(st_makepoint(:longitude, :latitude), 4326)::geography,
				    :accuracy, :capturedAt, :now
				)
				on conflict (operator_id) do update set
				    location = excluded.location,
				    accuracy_m = excluded.accuracy_m,
				    captured_at = excluded.captured_at,
				    updated_at = excluded.updated_at
				where operator_locations.captured_at < excluded.captured_at
				""", new MapSqlParameterSource()
				.addValue("operatorId", operatorId)
				.addValue("longitude", request.longitude())
				.addValue("latitude", request.latitude())
				.addValue("accuracy", request.accuracyMeters())
				.addValue("capturedAt", java.sql.Timestamp.from(request.capturedAt()))
				.addValue("now", java.sql.Timestamp.from(now)));
		// applied=false: a location with an equal or newer capturedAt is already stored; this one was ignored.
		return new LocationResponse(request.latitude(), request.longitude(), request.accuracyMeters(),
				request.capturedAt(), applied > 0);
	}

	private ServiceZoneResponse saveZone(UUID zoneId, UUID operatorId, ServiceZoneRequest request, boolean update) {
		validateGeoJsonType(request.geoJson());
		Instant now = clock.instant();
		MapSqlParameterSource parameters = new MapSqlParameterSource()
				.addValue("id", zoneId)
				.addValue("operatorId", operatorId)
				.addValue("name", request.name().trim())
				.addValue("geoJson", request.geoJson().toString())
				.addValue("active", active(request))
				.addValue("now", java.sql.Timestamp.from(now));
		Boolean valid = jdbc.queryForObject("""
				with candidate as (
				  select st_setsrid(st_geomfromgeojson(:geoJson), 4326) geometry
				)
				select st_isvalid(geometry)
				   and not st_isempty(geometry)
				   and st_dimension(geometry) = 2
				   and st_area(geometry) > 0
				   and st_coveredby(geometry, st_makeenvelope(-180, -90, 180, 90, 4326))
				from candidate
				""", parameters, Boolean.class);
		if (!Boolean.TRUE.equals(valid)) {
			throw invalidZone();
		}
		int affected;
		if (update) {
			affected = jdbc.update("""
					update operator_service_zones
					set name = :name,
					    zone = st_multi(st_setsrid(st_geomfromgeojson(:geoJson), 4326)),
					    active = :active,
					    updated_at = :now
					where id = :id and operator_id = :operatorId
					""", parameters);
			if (affected == 0) {
				throw zoneNotFound();
			}
		}
		else {
			affected = jdbc.update("""
					insert into operator_service_zones
					    (id, operator_id, name, zone, active, created_at, updated_at)
					values (
					    :id, :operatorId, :name,
					    st_multi(st_setsrid(st_geomfromgeojson(:geoJson), 4326)),
					    :active, :now, :now
					)
					""", parameters);
		}
		return new ServiceZoneResponse(zoneId, request.name().trim(), request.geoJson(), active(request));
	}

	private UUID operatorId(UUID userId) {
		return operatorRepository.findByUserId(userId).map(OperatorEntity::getId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OPERATOR_PROFILE_NOT_FOUND",
						"Operator profile was not found."));
	}

	private void validateGeoJsonType(JsonNode geoJson) {
		String type = geoJson.path("type").asText();
		if (!type.equals("Polygon") && !type.equals("MultiPolygon")) {
			throw invalidZone();
		}
		if (!geoJson.has("coordinates") || !geoJson.get("coordinates").isArray()) {
			throw invalidZone();
		}
	}

	private boolean active(ServiceZoneRequest request) {
		return request.active() == null || request.active();
	}

	private void validateLocation(LocationRequest request) {
		if (!Double.isFinite(request.latitude()) || request.latitude() < -90 || request.latitude() > 90
				|| !Double.isFinite(request.longitude()) || request.longitude() < -180 || request.longitude() > 180
				|| !Double.isFinite(request.accuracyMeters()) || request.accuracyMeters() <= 0) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OPERATOR_LOCATION",
					"Operator location is invalid.");
		}
	}

	private ApiException invalidZone() {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SERVICE_ZONE",
				"Service zone must be a valid non-empty Polygon or MultiPolygon.");
	}

	private ApiException zoneNotFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "SERVICE_ZONE_NOT_FOUND", "Service zone was not found.");
	}

	private void auditZone(String eventType, UUID userId, UUID zoneId, boolean active) {
		auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), eventType, "OPERATOR", userId,
				"OPERATOR_SERVICE_ZONE", zoneId, Map.of("active", active), clock.instant()));
	}
}
