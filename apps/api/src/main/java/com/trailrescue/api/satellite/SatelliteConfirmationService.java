package com.trailrescue.api.satellite;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.satellite.SatelliteSmsSender.SmsMessage;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SatelliteConfirmationService {

	static final String TEMPLATE_OPERATOR_ACCEPTED = "SATELLITE_OPERATOR_ACCEPTED";
	private static final int SMS_LIMIT = 160;

	private final NamedParameterJdbcTemplate jdbc;
	private final SatelliteSmsSender smsSender;
	private final AuditEventRepository auditEventRepository;

	public SatelliteConfirmationService(NamedParameterJdbcTemplate jdbc, SatelliteSmsSender smsSender,
			AuditEventRepository auditEventRepository) {
		this.jdbc = jdbc;
		this.smsSender = smsSender;
		this.auditEventRepository = auditEventRepository;
	}

	@Transactional
	public void sendOperatorAcceptedConfirmation(UUID jobId, Instant now) {
		Optional<ConfirmationTarget> target = findConfirmationTarget(jobId);
		if (target.isEmpty() || notificationExists(jobId)) {
			return;
		}

		ConfirmationTarget value = target.get();
		String body = acceptedMessageBody(value.publicReference(), value.operatorName(), value.operatorPhone());
		UUID notificationId = insertNotification(jobId, value.sender(), body, now);
		try {
			var result = smsSender.send(new SmsMessage(jobId, value.sender(), body, TEMPLATE_OPERATOR_ACCEPTED));
			markNotificationSent(notificationId, result.providerMessageId(), now);
			auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "SATELLITE_CONFIRMATION_SMS_SENT",
					"SYSTEM", null, "JOB", jobId, Map.of("notificationId", notificationId.toString()), now));
		}
		catch (SatelliteSmsDeliveryException exception) {
			markNotificationFailed(notificationId, exception.getMessage(), now);
			createEscalation(jobId, now);
			auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "SATELLITE_CONFIRMATION_SMS_FAILED",
					"SYSTEM", null, "JOB", jobId,
					Map.of("notificationId", notificationId.toString(), "error", exception.getMessage()), now));
		}
	}

	static String acceptedMessageBody(String publicReference, String operatorName, String operatorPhone) {
		String name = operatorName == null || operatorName.isBlank() ? "operator" : operatorName.trim();
		String phone = operatorPhone == null || operatorPhone.isBlank() ? null : operatorPhone.trim();
		if (phone != null) {
			String prefix = "TrailRescue: ";
			String suffix = " accepted. Call " + phone + ". If injured/danger call 911. Ref "
					+ publicReference + ".";
			int maxNameLength = SMS_LIMIT - prefix.length() - suffix.length();
			if (maxNameLength >= 8) {
				return prefix + abbreviate(name, maxNameLength) + suffix;
			}
			String fallback = "TrailRescue: operator accepted. Call " + phone
					+ ". If injured/danger call 911. Ref " + publicReference + ".";
			if (fallback.length() <= SMS_LIMIT) {
				return fallback;
			}
		}
		return "TrailRescue: operator accepted. If injured/danger call 911. Ref " + publicReference + ".";
	}

	private Optional<ConfirmationTarget> findConfirmationTarget(UUID jobId) {
		return jdbc.query("""
				select j.public_reference, o.business_name, o.phone operator_phone, sm.sender
				from jobs j
				join operators o on o.id = j.operator_id
				join satellite_messages sm on sm.job_id = j.id
				where j.id = :jobId
				  and j.origin = 'SATELLITE_SMS'
				  and j.status = 'ACCEPTED'
				order by sm.created_at
				limit 1
				""", Map.of("jobId", jobId), (rs, row) -> new ConfirmationTarget(
				rs.getString("public_reference"),
				rs.getString("business_name"),
				rs.getString("operator_phone"),
				rs.getString("sender"))).stream().findFirst();
	}

	private boolean notificationExists(UUID jobId) {
		Integer count = jdbc.queryForObject("""
				select count(*) from notifications
				where job_id = :jobId and template = :template
				""", Map.of("jobId", jobId, "template", TEMPLATE_OPERATOR_ACCEPTED), Integer.class);
		return count != null && count > 0;
	}

	private UUID insertNotification(UUID jobId, String recipient, String body, Instant now) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into notifications
				    (id, channel, recipient, body, template, status, job_id, created_at, updated_at)
				values (:id, 'SMS', :recipient, :body, :template, 'QUEUED', :jobId, :now, :now)
				""", new MapSqlParameterSource()
				.addValue("id", id)
				.addValue("recipient", recipient)
				.addValue("body", body)
				.addValue("template", TEMPLATE_OPERATOR_ACCEPTED)
				.addValue("jobId", jobId)
				.addValue("now", java.sql.Timestamp.from(now)));
		return id;
	}

	private void markNotificationSent(UUID notificationId, String providerMessageId, Instant now) {
		jdbc.update("""
				update notifications
				set status = 'SENT', provider_message_id = :providerMessageId, updated_at = :now
				where id = :id
				""", Map.of("id", notificationId,
				"providerMessageId", providerMessageId,
				"now", java.sql.Timestamp.from(now)));
	}

	private void markNotificationFailed(UUID notificationId, String error, Instant now) {
		jdbc.update("""
				update notifications
				set status = 'FAILED', error = :error, updated_at = :now
				where id = :id
				""", Map.of("id", notificationId,
				"error", error == null ? "SMS delivery failed." : error,
				"now", java.sql.Timestamp.from(now)));
	}

	private void createEscalation(UUID jobId, Instant now) {
		jdbc.update("""
				insert into dispatch_escalations
				    (id, job_id, escalation_type, status, created_at)
				values (:id, :jobId, 'SATELLITE_CONFIRMATION_SMS_FAILED', 'OPEN', :now)
				on conflict (job_id, escalation_type) do nothing
				""", Map.of("id", UUID.randomUUID(), "jobId", jobId, "now", java.sql.Timestamp.from(now)));
	}

	private static String abbreviate(String value, int maxLength) {
		if (value.length() <= maxLength) {
			return value;
		}
		return value.substring(0, maxLength);
	}

	private record ConfirmationTarget(String publicReference, String operatorName, String operatorPhone,
			String sender) {
	}
}
