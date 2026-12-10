package com.trailrescue.api.operators;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OperatorDispatchReadinessRepository {

	private final NamedParameterJdbcTemplate jdbc;

	public OperatorDispatchReadinessRepository(NamedParameterJdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public boolean hasActiveServiceZone(UUID operatorId) {
		try {
			Integer count = jdbc.queryForObject("""
					select count(*) from operator_service_zones
					where operator_id = :operatorId and active = true
					""", Map.of("operatorId", operatorId), Integer.class);
			return count != null && count > 0;
		}
		catch (DataAccessException exception) {
			return false;
		}
	}

	public boolean hasDispatchReadyLocation(UUID operatorId, Instant freshAfter, int maximumAccuracyMeters) {
		try {
			Integer count = jdbc.queryForObject("""
					select count(*) from operator_locations
					where operator_id = :operatorId
					  and captured_at >= :freshAfter
					  and accuracy_m <= :maximumAccuracy
					""", Map.of("operatorId", operatorId, "freshAfter", java.sql.Timestamp.from(freshAfter),
					"maximumAccuracy", maximumAccuracyMeters), Integer.class);
			return count != null && count > 0;
		}
		catch (DataAccessException exception) {
			return false;
		}
	}
}
