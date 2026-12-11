package com.trailrescue.api.satellite;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.jobs.JobActorType;
import com.trailrescue.api.jobs.JobOrigin;
import com.trailrescue.api.jobs.JobTransitionService;
import com.trailrescue.api.jobs.SituationType;
import com.trailrescue.api.riders.VehicleType;
import com.trailrescue.api.satellite.AdminSatelliteController.CreateJobFromSatelliteMessageRequest;
import com.trailrescue.api.satellite.SatelliteCoordinateParser.ParsedCoordinate;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;

import tools.jackson.databind.ObjectMapper;

@Service
public class SatelliteMessageService {

	private static final String PROVIDER_TWILIO = "TWILIO_SMS";
	private static final int MAX_NOTE_LENGTH = 255;
	static final String STATUS_HELD = "HELD";
	static final String HOLD_SENDER_HAS_OPEN_JOB = "SENDER_HAS_OPEN_JOB";
	static final String HOLD_RATE_LIMITED = "RATE_LIMITED";

	private final SatelliteMessageRepository repository;
	private final SatelliteCoordinateParser parser;
	private final JobTransitionService transitionService;
	private final AuditEventRepository auditEventRepository;
	private final ObjectMapper objectMapper;
	private final SatelliteProperties properties;
	private final Clock clock = Clock.systemUTC();

	public SatelliteMessageService(SatelliteMessageRepository repository, SatelliteCoordinateParser parser,
			JobTransitionService transitionService, AuditEventRepository auditEventRepository,
			ObjectMapper objectMapper, SatelliteProperties properties) {
		this.repository = repository;
		this.parser = parser;
		this.transitionService = transitionService;
		this.auditEventRepository = auditEventRepository;
		this.objectMapper = objectMapper;
		this.properties = properties;
	}

	@Transactional
	public SatelliteMessageView receiveTwilioSms(MultiValueMap<String, String> form) {
		String messageSid = first(form, "MessageSid");
		var existing = repository.findByProviderMessageId(PROVIDER_TWILIO, messageSid);
		if (existing.isPresent()) {
			return existing.get();
		}

		String body = first(form, "Body");
		String sender = required(form, "From");
		String recipient = required(form, "To");
		Instant now = clock.instant();
		// Serialize intake per sender so concurrent messages cannot both pass the limits below.
		repository.lockSender(sender);
		var duplicate = repository.findByProviderMessageId(PROVIDER_TWILIO, messageSid);
		if (duplicate.isPresent()) {
			return duplicate.get();
		}
		var coordinate = parser.parse(body);
		String holdReason = coordinate.isPresent() ? holdReason(sender, now) : null;
		String parseStatus = coordinate.isEmpty() ? "FAILED" : holdReason != null ? STATUS_HELD : "PARSED";
		String parseError = coordinate.isEmpty() ? "COORDINATES_NOT_FOUND" : holdReason;
		UUID messageId = repository.insertMessage(PROVIDER_TWILIO, blankToNull(messageSid), sender, recipient,
				body == null ? "" : body, rawPayload(form), coordinate.orElse(null), parseStatus, parseError, now);
		SatelliteMessageView message = repository.find(messageId).orElseThrow();
		if (message.jobId() != null || !"PARSED".equals(message.parseStatus())) {
			if (coordinate.isEmpty()) {
				auditSatelliteFailure(message.id(), "SATELLITE_PARSE_FAILED", "COORDINATES_NOT_FOUND", now);
			}
			else if (holdReason != null) {
				auditSatelliteFailure(message.id(), "SATELLITE_MESSAGE_HELD", holdReason, now);
			}
			return message;
		}

		// Jobs from satellite SMS stay REQUESTED until an admin confirms dispatch: the sender is unverified.
		createLinkedJob(message.id(), null, JobOrigin.SATELLITE_SMS, VehicleType.OTHER, SituationType.OTHER,
				notesFrom(body), coordinate.get(), "PARSED", JobActorType.WEBHOOK, null, now);
		return repository.find(message.id()).orElseThrow();
	}

	@Transactional(readOnly = true)
	public List<SatelliteMessageView> list(String status, int limit) {
		return repository.list(blankToNull(status), Math.min(Math.max(limit, 1), 100));
	}

	@Transactional
	public SatelliteMessageView createJobFromFailedMessage(UUID adminUserId, UUID messageId,
			CreateJobFromSatelliteMessageRequest request) {
		SatelliteMessageView message = repository.find(messageId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SATELLITE_MESSAGE_NOT_FOUND",
						"Satellite message was not found."));
		UUID previousJobId = message.jobId();
		if (previousJobId != null && !"CANCELLED".equals(repository.findJobStatus(previousJobId).orElse(null))) {
			// Only a cancelled job (e.g. operator cancelled) may be replaced by a recreated job.
			throw new ApiException(HttpStatus.CONFLICT, "SATELLITE_MESSAGE_JOB_EXISTS",
					"Satellite message is already linked to a job.");
		}
		validateCoordinates(request.latitude(), request.longitude());
		ParsedCoordinate coordinate = new ParsedCoordinate(request.latitude(), request.longitude(), 1.0,
				"ADMIN_MANUAL");
		// The new job stays REQUESTED until an admin confirms dispatch.
		UUID jobId = createLinkedJob(messageId, previousJobId, JobOrigin.ADMIN, request.vehicleType(),
				request.situationType(), trimToLength(request.notes(), MAX_NOTE_LENGTH), coordinate,
				"MANUAL_JOB_CREATED", JobActorType.ADMIN, adminUserId, clock.instant());
		if (previousJobId == null) {
			auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "SATELLITE_MESSAGE_MANUAL_JOB_CREATED",
					"ADMIN", adminUserId, "SATELLITE_MESSAGE", messageId, Map.of("jobId", jobId.toString()),
					clock.instant()));
		}
		else {
			auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "SATELLITE_JOB_RECREATED",
					"ADMIN", adminUserId, "SATELLITE_MESSAGE", messageId,
					Map.of("jobId", jobId.toString(), "previousJobId", previousJobId.toString()), clock.instant()));
		}
		return repository.find(messageId).orElseThrow();
	}

	private UUID createLinkedJob(UUID messageId, UUID expectedJobId, JobOrigin origin, VehicleType vehicleType, SituationType situationType,
			String notes, ParsedCoordinate coordinate, String messageStatus, JobActorType actorType, UUID actorId,
			Instant now) {
		UUID jobId = repository.insertJob(origin, vehicleType, situationType, notes, coordinate.latitude(),
				coordinate.longitude(), now);
		transitionService.recordCreated(jobId, actorType, actorId);
		if (!repository.attachJob(messageId, expectedJobId, jobId, coordinate, messageStatus, now)) {
			// A concurrent request already linked a job; roll back this one so it is never dispatched.
			throw new ApiException(HttpStatus.CONFLICT, "SATELLITE_MESSAGE_JOB_EXISTS",
					"Satellite message is already linked to a job.");
		}
		return jobId;
	}

	private String holdReason(String sender, Instant now) {
		if (repository.countOpenJobsForSender(sender) >= properties.maxOpenJobsPerSender()) {
			return HOLD_SENDER_HAS_OPEN_JOB;
		}
		if (repository.countMessagesFromSenderSince(sender, now.minus(Duration.ofHours(1)))
				>= properties.maxMessagesPerSenderPerHour()) {
			return HOLD_RATE_LIMITED;
		}
		return null;
	}

	private void auditSatelliteFailure(UUID messageId, String eventType, String reason, Instant now) {
		// Never include sender phone numbers or message bodies in audit metadata or logs.
		auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), eventType,
				"WEBHOOK", null, "SATELLITE_MESSAGE", messageId, Map.of("reason", reason), now));
	}

	private static void validateCoordinates(double latitude, double longitude) {
		if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
				|| latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SATELLITE_LOCATION",
					"Location coordinates are invalid.");
		}
	}

	private String rawPayload(MultiValueMap<String, String> form) {
		try {
			return objectMapper.writeValueAsString(form);
		}
		catch (Exception exception) {
			throw new IllegalStateException("Unable to serialize Twilio payload.", exception);
		}
	}

	private static String notesFrom(String body) {
		return trimToLength(body, MAX_NOTE_LENGTH);
	}

	private static String trimToLength(String value, int maxLength) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
	}

	private static String required(MultiValueMap<String, String> form, String key) {
		String value = first(form, key);
		if (value == null || value.isBlank()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "TWILIO_PAYLOAD_INVALID",
					key + " is required.");
		}
		return value;
	}

	private static String first(MultiValueMap<String, String> form, String key) {
		return form.getFirst(key);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
