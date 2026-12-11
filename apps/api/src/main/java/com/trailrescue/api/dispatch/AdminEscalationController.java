package com.trailrescue.api.dispatch;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.common.ApiException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin escalation queue (no operator available, operator-cancelled satellite jobs, failed satellite SMS).
 * ADMIN role is enforced for /v1/admin/** in SecurityConfig.
 */
@RestController
@RequestMapping("/v1/admin/escalations")
public class AdminEscalationController {

	private final AdminEscalationService service;

	public AdminEscalationController(AdminEscalationService service) {
		this.service = service;
	}

	@GetMapping
	public List<EscalationView> list(@RequestParam(defaultValue = "OPEN") EscalationStatus status,
			@RequestParam(defaultValue = "50") int limit) {
		return service.list(status, limit);
	}

	@PostMapping("/{escalationId}/resolve")
	public EscalationView resolve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID escalationId,
			@Valid @RequestBody(required = false) ResolveEscalationRequest request) {
		return service.resolve(UUID.fromString(jwt.getSubject()), escalationId,
				request == null ? null : request.note());
	}

	public enum EscalationStatus {
		OPEN, RESOLVED
	}

	public record ResolveEscalationRequest(@Size(max = 200) String note) {
	}

	public record EscalationView(UUID escalationId, UUID jobId, String publicReference, String jobStatus,
			String escalationType, String status, Instant createdAt, Instant resolvedAt, UUID satelliteMessageId) {
	}
}

@Service
class AdminEscalationService {

	private static final int MAX_LIMIT = 200;

	private static final String SELECT = """
			select e.id, e.job_id, j.public_reference, j.status job_status, e.escalation_type, e.status,
			       e.created_at, e.resolved_at,
			       coalesce(e.satellite_message_id, (
			           select sm.id from satellite_messages sm where sm.job_id = e.job_id
			           order by sm.created_at limit 1)) satellite_message_id
			from dispatch_escalations e
			join jobs j on j.id = e.job_id
			""";

	private final NamedParameterJdbcTemplate jdbc;
	private final AuditEventRepository auditEventRepository;
	private final Clock clock = Clock.systemUTC();

	AdminEscalationService(NamedParameterJdbcTemplate jdbc, AuditEventRepository auditEventRepository) {
		this.jdbc = jdbc;
		this.auditEventRepository = auditEventRepository;
	}

	@Transactional(readOnly = true)
	public List<AdminEscalationController.EscalationView> list(AdminEscalationController.EscalationStatus status,
			int limit) {
		return jdbc.query(SELECT + """
				where e.status = :status
				order by e.created_at desc, e.id desc
				limit :limit
				""", new MapSqlParameterSource()
				.addValue("status", status.name())
				.addValue("limit", Math.min(Math.max(limit, 1), MAX_LIMIT)), (rs, row) -> map(rs));
	}

	/**
	 * Idempotent: resolving an already resolved escalation returns it unchanged with no new audit. The note is
	 * stored but never copied into audit metadata.
	 */
	@Transactional
	public AdminEscalationController.EscalationView resolve(UUID adminUserId, UUID escalationId, String note) {
		Optional<Locked> locked = jdbc.query("""
				select status, escalation_type, job_id from dispatch_escalations where id = :id for update
				""", Map.of("id", escalationId), (rs, row) -> new Locked(rs.getString("status"),
				rs.getString("escalation_type"), rs.getObject("job_id", UUID.class))).stream().findFirst();
		if (locked.isEmpty()) {
			throw new ApiException(HttpStatus.NOT_FOUND, "ESCALATION_NOT_FOUND", "Escalation was not found.");
		}
		if (!"RESOLVED".equals(locked.get().status())) {
			Instant now = clock.instant();
			jdbc.update("""
					update dispatch_escalations
					set status = 'RESOLVED', resolved_at = :now, resolved_by = :adminUserId, resolution_note = :note
					where id = :id
					""", new MapSqlParameterSource()
					.addValue("id", escalationId)
					.addValue("now", java.sql.Timestamp.from(now))
					.addValue("adminUserId", adminUserId)
					.addValue("note", note == null || note.isBlank() ? null : note.trim()));
			auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "ADMIN_ESCALATION_RESOLVED", "ADMIN",
					adminUserId, "DISPATCH_ESCALATION", escalationId,
					Map.of("escalationType", locked.get().escalationType(), "jobId", locked.get().jobId().toString()),
					now));
		}
		return jdbc.query(SELECT + "where e.id = :id", Map.of("id", escalationId), (rs, row) -> map(rs))
				.getFirst();
	}

	private static AdminEscalationController.EscalationView map(ResultSet rs) throws SQLException {
		java.sql.Timestamp resolvedAt = rs.getTimestamp("resolved_at");
		return new AdminEscalationController.EscalationView(
				rs.getObject("id", UUID.class),
				rs.getObject("job_id", UUID.class),
				rs.getString("public_reference"),
				rs.getString("job_status"),
				rs.getString("escalation_type"),
				rs.getString("status"),
				rs.getTimestamp("created_at").toInstant(),
				resolvedAt == null ? null : resolvedAt.toInstant(),
				rs.getObject("satellite_message_id", UUID.class));
	}

	private record Locked(String status, String escalationType, UUID jobId) {
	}
}
