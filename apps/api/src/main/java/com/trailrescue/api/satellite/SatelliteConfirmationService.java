package com.trailrescue.api.satellite;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.satellite.SatelliteSmsSender.SmsMessage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * SMS notices to satellite senders (who have no app).
 * <p>
 * Delivery model: the notice is queued as a PENDING notifications row inside the caller's transaction, and the
 * provider call happens only after that transaction commits. A rolled-back transaction therefore never sends.
 * Each notification is atomically claimed (PENDING to SENDING) before the provider call, and notifications are
 * unique per (job, template), so retries never double-send. The outcome (SENT/FAILED, failure escalation and
 * audit) is written in a new transaction.
 */
@Service
public class SatelliteConfirmationService {

	static final String TEMPLATE_OPERATOR_ACCEPTED = "SATELLITE_OPERATOR_ACCEPTED";
	static final String TEMPLATE_OPERATOR_CANCELLED = "SATELLITE_OPERATOR_CANCELLED";
	static final String TEMPLATE_REQUEST_CLOSED = "SATELLITE_REQUEST_CLOSED";
	static final String ESCALATION_OPERATOR_CANCELLED = "OPERATOR_CANCELLED_SATELLITE";
	private static final int SMS_LIMIT = 160;

	private static final Logger log = LoggerFactory.getLogger(SatelliteConfirmationService.class);

	/** Per-template failure escalation and audit event names. */
	private static final Map<String, Outcome> OUTCOMES = Map.of(
			TEMPLATE_OPERATOR_ACCEPTED, new Outcome("SATELLITE_CONFIRMATION_SMS_FAILED",
					"SATELLITE_CONFIRMATION_SMS_SENT", "SATELLITE_CONFIRMATION_SMS_FAILED"),
			TEMPLATE_OPERATOR_CANCELLED, new Outcome("SATELLITE_CANCELLATION_SMS_FAILED",
					"SATELLITE_CANCELLATION_SMS_SENT", "SATELLITE_CANCELLATION_SMS_FAILED"),
			TEMPLATE_REQUEST_CLOSED, new Outcome("SATELLITE_CLOSURE_SMS_FAILED",
					"SATELLITE_CLOSURE_SMS_SENT", "SATELLITE_CLOSURE_SMS_FAILED"));

	private final NamedParameterJdbcTemplate jdbc;
	private final SatelliteSmsSender smsSender;
	private final AuditEventRepository auditEventRepository;
	private final TransactionTemplate newTransaction;
	private final Clock clock = Clock.systemUTC();

	public SatelliteConfirmationService(NamedParameterJdbcTemplate jdbc, SatelliteSmsSender smsSender,
			AuditEventRepository auditEventRepository, PlatformTransactionManager transactionManager) {
		this.jdbc = jdbc;
		this.smsSender = smsSender;
		this.auditEventRepository = auditEventRepository;
		this.newTransaction = new TransactionTemplate(transactionManager);
		this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	/** Operator accepted a satellite job: text the sender the operator's name/phone. */
	@Transactional
	public void sendOperatorAcceptedConfirmation(UUID jobId, Instant now) {
		findConfirmationTarget(jobId).ifPresent(target -> queue(jobId, target.sender(), TEMPLATE_OPERATOR_ACCEPTED,
				acceptedMessageBody(target.publicReference(), target.operatorName(), target.operatorPhone()), now));
	}

	/**
	 * Assigned operator cancelled a satellite job: open an admin escalation and text the sender. No-op for jobs
	 * without a linked satellite message or with an app rider.
	 */
	@Transactional
	public void sendOperatorCancelledNotice(UUID jobId, Instant now) {
		Optional<SenderTarget> target = findSenderTarget(jobId);
		if (target.isEmpty()) {
			return;
		}
		createEscalation(jobId, ESCALATION_OPERATOR_CANCELLED, now);
		auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "SATELLITE_OPERATOR_CANCELLED_ESCALATED",
				"SYSTEM", null, "JOB", jobId, Map.of("escalationType", ESCALATION_OPERATOR_CANCELLED), now));
		queue(jobId, target.get().sender(), TEMPLATE_OPERATOR_CANCELLED,
				cancelledMessageBody(target.get().publicReference()), now);
	}

	/** Admin closed an in-progress satellite job: tell the sender how to get help again. No escalation. */
	@Transactional
	public void sendRequestClosedNotice(UUID jobId, Instant now) {
		findSenderTarget(jobId).ifPresent(target -> queue(jobId, target.sender(), TEMPLATE_REQUEST_CLOSED,
				closedMessageBody(target.publicReference()), now));
	}

	static String cancelledMessageBody(String publicReference) {
		String body = "TrailRescue: your operator cancelled. Dispatch is arranging other help. If in danger use SOS."
				+ " Ref " + publicReference + ".";
		return body.length() <= SMS_LIMIT ? body
				: "TrailRescue: your operator cancelled. Dispatch is arranging other help. If in danger use SOS.";
	}

	static String closedMessageBody(String publicReference) {
		String body = "TrailRescue: dispatch closed your rescue request " + publicReference
				+ ". If you still need help, send your position again or use SOS.";
		return body.length() <= SMS_LIMIT ? body
				: "TrailRescue: dispatch closed your rescue request. If you still need help, send your position again"
						+ " or use SOS.";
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

	/**
	 * Inserts a PENDING notification (at most one per job and template) and schedules delivery after commit.
	 */
	private void queue(UUID jobId, String recipient, String template, String body, Instant now) {
		List<UUID> inserted = jdbc.query("""
				insert into notifications
				    (id, channel, recipient, body, template, status, job_id, created_at, updated_at)
				values (:id, 'SMS', :recipient, :body, :template, 'PENDING', :jobId, :now, :now)
				on conflict (job_id, template) where job_id is not null do nothing
				returning id
				""", new MapSqlParameterSource()
				.addValue("id", UUID.randomUUID())
				.addValue("recipient", recipient)
				.addValue("body", body)
				.addValue("template", template)
				.addValue("jobId", jobId)
				.addValue("now", java.sql.Timestamp.from(now)), (rs, row) -> rs.getObject(1, UUID.class));
		if (inserted.isEmpty()) {
			return;
		}
		UUID notificationId = inserted.getFirst();
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					deliver(notificationId);
				}
			});
		}
		else {
			deliver(notificationId);
		}
	}

	/**
	 * Claims and sends one PENDING notification. Never throws: any provider failure is recorded as FAILED with
	 * an admin escalation. Safe to call more than once for the same notification.
	 */
	void deliver(UUID notificationId) {
		try {
			Optional<Claimed> claimed = newTransaction.execute(status -> claim(notificationId));
			if (claimed == null || claimed.isEmpty()) {
				return;
			}
			Claimed notification = claimed.get();
			String providerMessageId = null;
			String error = null;
			try {
				providerMessageId = smsSender.send(new SmsMessage(notification.jobId(), notification.recipient(),
						notification.body(), notification.template())).providerMessageId();
			}
			catch (RuntimeException exception) {
				error = exception instanceof SatelliteSmsDeliveryException && exception.getMessage() != null
						? exception.getMessage()
						: "SMS delivery failed (" + exception.getClass().getSimpleName() + ").";
			}
			String finalProviderMessageId = providerMessageId;
			String finalError = error;
			newTransaction.executeWithoutResult(status -> recordOutcome(notification, finalProviderMessageId,
					finalError));
		}
		catch (RuntimeException exception) {
			// Delivery runs after the business transaction committed; never propagate. Do not log recipient/body.
			log.error("Satellite notification {} delivery bookkeeping failed", notificationId, exception);
		}
	}

	private Optional<Claimed> claim(UUID notificationId) {
		Instant now = clock.instant();
		return jdbc.query("""
				update notifications set status = 'SENDING', updated_at = :now
				where id = :id and status = 'PENDING'
				returning job_id, recipient, body, template
				""", Map.of("id", notificationId, "now", java.sql.Timestamp.from(now)), (rs, row) -> new Claimed(
				notificationId,
				rs.getObject("job_id", UUID.class),
				rs.getString("recipient"),
				rs.getString("body"),
				rs.getString("template"))).stream().findFirst();
	}

	private void recordOutcome(Claimed notification, String providerMessageId, String error) {
		Instant now = clock.instant();
		Outcome outcome = OUTCOMES.get(notification.template());
		if (error == null) {
			jdbc.update("""
					update notifications
					set status = 'SENT', provider_message_id = :providerMessageId, updated_at = :now
					where id = :id
					""", new MapSqlParameterSource()
					.addValue("id", notification.id())
					.addValue("providerMessageId", providerMessageId)
					.addValue("now", java.sql.Timestamp.from(now)));
			auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), outcome.sentEvent(), "SYSTEM", null,
					"JOB", notification.jobId(), Map.of("notificationId", notification.id().toString()), now));
			return;
		}
		jdbc.update("""
				update notifications set status = 'FAILED', error = :error, updated_at = :now where id = :id
				""", Map.of("id", notification.id(), "error", error, "now", java.sql.Timestamp.from(now)));
		createEscalation(notification.jobId(), outcome.escalationType(), now);
		auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), outcome.failedEvent(), "SYSTEM", null,
				"JOB", notification.jobId(),
				Map.of("notificationId", notification.id().toString(), "error", error), now));
	}

	private Optional<ConfirmationTarget> findConfirmationTarget(UUID jobId) {
		// Any job linked to a satellite message without an app rider (SATELLITE_SMS or admin-created/recreated).
		return jdbc.query("""
				select j.public_reference, o.business_name, o.phone operator_phone, sm.sender
				from jobs j
				join operators o on o.id = j.operator_id
				join satellite_messages sm on sm.job_id = j.id
				where j.id = :jobId
				  and j.rider_id is null
				  and j.status = 'ACCEPTED'
				order by sm.created_at
				limit 1
				""", Map.of("jobId", jobId), (rs, row) -> new ConfirmationTarget(
				rs.getString("public_reference"),
				rs.getString("business_name"),
				rs.getString("operator_phone"),
				rs.getString("sender"))).stream().findFirst();
	}

	private Optional<SenderTarget> findSenderTarget(UUID jobId) {
		return jdbc.query("""
				select j.public_reference, sm.sender
				from jobs j
				join satellite_messages sm on sm.job_id = j.id
				where j.id = :jobId and j.rider_id is null
				order by sm.created_at
				limit 1
				""", Map.of("jobId", jobId), (rs, row) -> new SenderTarget(
				rs.getString("public_reference"), rs.getString("sender"))).stream().findFirst();
	}

	private void createEscalation(UUID jobId, String escalationType, Instant now) {
		jdbc.update("""
				insert into dispatch_escalations
				    (id, job_id, escalation_type, status, created_at, satellite_message_id)
				values (:id, :jobId, :escalationType, 'OPEN', :now,
				    (select sm.id from satellite_messages sm where sm.job_id = :jobId order by sm.created_at limit 1))
				on conflict (job_id, escalation_type) do nothing
				""", Map.of("id", UUID.randomUUID(), "jobId", jobId, "escalationType", escalationType,
				"now", java.sql.Timestamp.from(now)));
	}

	private static String abbreviate(String value, int maxLength) {
		if (value.length() <= maxLength) {
			return value;
		}
		return value.substring(0, maxLength);
	}

	private record Outcome(String escalationType, String sentEvent, String failedEvent) {
	}

	private record Claimed(UUID id, UUID jobId, String recipient, String body, String template) {
	}

	private record SenderTarget(String publicReference, String sender) {
	}

	private record ConfirmationTarget(String publicReference, String operatorName, String operatorPhone,
			String sender) {
	}
}
