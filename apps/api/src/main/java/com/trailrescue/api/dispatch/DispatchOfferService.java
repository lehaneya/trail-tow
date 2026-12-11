package com.trailrescue.api.dispatch;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.trailrescue.api.audit.AuditEventEntity;
import com.trailrescue.api.audit.AuditEventRepository;
import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.dispatch.DispatchOfferController.OfferResponse;
import com.trailrescue.api.jobs.JobActorType;
import com.trailrescue.api.jobs.JobRepository;
import com.trailrescue.api.jobs.JobStatus;
import com.trailrescue.api.jobs.JobTransitionService;
import com.trailrescue.api.satellite.SatelliteConfirmationService;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DispatchOfferService {

	private final NamedParameterJdbcTemplate jdbc;
	private final JobRepository jobRepository;
	private final JobTransitionService transitionService;
	private final DispatchRepository dispatchRepository;
	private final AuditEventRepository auditEventRepository;
	private final SatelliteConfirmationService satelliteConfirmationService;
	private final Clock clock = Clock.systemUTC();

	public DispatchOfferService(NamedParameterJdbcTemplate jdbc, JobRepository jobRepository,
			JobTransitionService transitionService, DispatchRepository dispatchRepository,
			AuditEventRepository auditEventRepository,
			SatelliteConfirmationService satelliteConfirmationService) {
		this.jdbc = jdbc;
		this.jobRepository = jobRepository;
		this.transitionService = transitionService;
		this.dispatchRepository = dispatchRepository;
		this.auditEventRepository = auditEventRepository;
		this.satelliteConfirmationService = satelliteConfirmationService;
	}

	@Transactional(readOnly = true)
	public Optional<OfferResponse> current(UUID userId) {
		return jdbc.query("""
				select d.id, d.job_id, d.distance_m, d.sent_at, d.expires_at
				from dispatch_offers d
				join operators o on o.id = d.operator_id
				where o.user_id = :userId and d.status = 'SENT'
				""", Map.of("userId", userId), (rs, row) -> new OfferRow(
				rs.getObject("id", UUID.class),
				rs.getObject("job_id", UUID.class),
				rs.getInt("distance_m"),
				rs.getTimestamp("sent_at").toInstant(),
				rs.getTimestamp("expires_at").toInstant())).stream().findFirst()
				.map(row -> new OfferResponse(row.id(), row.distanceMeters(), row.sentAt(), row.expiresAt(),
						jobRepository.findForOperator(row.jobId(), userId).orElseThrow()));
	}

	@Transactional
	public OfferResponse accept(UUID userId, UUID offerId) {
		LockedOffer offer = lockOffer(userId, offerId);
		Instant now = clock.instant();
		if (offer.status().equals("ACCEPTED")) {
			return response(userId, offer);
		}
		if (!offer.status().equals("SENT") || !offer.expiresAt().isAfter(now)) {
			if (offer.status().equals("SENT")) {
				dispatchRepository.expireOffer(offer.id(), now);
			}
			throw new ApiException(HttpStatus.CONFLICT, "OFFER_EXPIRED", "Dispatch offer is no longer available.");
		}

		int accepted = jdbc.update("""
				update dispatch_offers set status = 'ACCEPTED', responded_at = :now
				where id = :id and status = 'SENT' and expires_at > :now
				""", Map.of("id", offer.id(), "now", java.sql.Timestamp.from(now)));
		if (accepted == 0) {
			throw new ApiException(HttpStatus.CONFLICT, "OFFER_EXPIRED", "Dispatch offer is no longer available.");
		}
		transitionService.transition(offer.jobId(), JobStatus.ACCEPTED, JobActorType.OPERATOR,
				userId, "OFFER_ACCEPTED", offer.operatorId());
		jdbc.update("""
				update operators set availability_status = 'BUSY', updated_at = :now
				where id = :operatorId
				""", Map.of("operatorId", offer.operatorId(), "now", java.sql.Timestamp.from(now)));
		dispatchRepository.completeAttempt(offer.jobId(), "ACCEPTED", now);
		auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "DISPATCH_OFFER_ACCEPTED",
				"OPERATOR", userId, "DISPATCH_OFFER", offer.id(),
				Map.of("jobId", offer.jobId().toString()), now));
		satelliteConfirmationService.sendOperatorAcceptedConfirmation(offer.jobId(), now);
		return response(userId, offer);
	}

	@Transactional
	public void decline(UUID userId, UUID offerId, String reason) {
		LockedOffer offer = lockOffer(userId, offerId);
		Instant now = clock.instant();
		if (!offer.status().equals("SENT") || !offer.expiresAt().isAfter(now)) {
			throw new ApiException(HttpStatus.CONFLICT, "OFFER_EXPIRED", "Dispatch offer is no longer available.");
		}
		jdbc.update("""
				update dispatch_offers set status = 'DECLINED', responded_at = :now
				where id = :id and status = 'SENT'
				""", Map.of("id", offer.id(), "now", java.sql.Timestamp.from(now)));
		transitionService.transition(offer.jobId(), JobStatus.DISPATCHING, JobActorType.OPERATOR,
				userId, reason, null);
		jdbc.update("""
				update dispatch_attempts set next_action_at = :now, updated_at = :now
				where job_id = :jobId and status = 'ACTIVE'
				""", Map.of("jobId", offer.jobId(), "now", java.sql.Timestamp.from(now)));
		auditEventRepository.save(new AuditEventEntity(UUID.randomUUID(), "DISPATCH_OFFER_DECLINED",
				"OPERATOR", userId, "DISPATCH_OFFER", offer.id(),
				Map.of("jobId", offer.jobId().toString(), "reasonCode", reason), now));
	}

	/**
	 * Lock order for every job-mutating path is: job row first, then offers/attempts. Rider/operator cancel,
	 * progress and the dispatch processor follow the same order, so accept/decline cannot deadlock with them.
	 */
	private LockedOffer lockOffer(UUID userId, UUID offerId) {
		UUID jobId = jdbc.query("""
				select d.job_id from dispatch_offers d
				join operators o on o.id = d.operator_id
				where d.id = :offerId and o.user_id = :userId
				""", Map.of("offerId", offerId, "userId", userId), (rs, row) -> rs.getObject(1, UUID.class))
				.stream().findFirst()
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND",
						"Dispatch offer was not found."));
		jobRepository.lockStatus(jobId);
		return jdbc.query("""
				select d.id, d.job_id, d.operator_id, d.status, d.distance_m, d.sent_at, d.expires_at
				from dispatch_offers d
				join operators o on o.id = d.operator_id
				where d.id = :offerId and o.user_id = :userId
				for update of d
				""", Map.of("offerId", offerId, "userId", userId), (rs, row) -> new LockedOffer(
				rs.getObject("id", UUID.class),
				rs.getObject("job_id", UUID.class),
				rs.getObject("operator_id", UUID.class),
				rs.getString("status"),
				rs.getInt("distance_m"),
				rs.getTimestamp("sent_at").toInstant(),
				rs.getTimestamp("expires_at").toInstant())).stream().findFirst()
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND",
						"Dispatch offer was not found."));
	}

	private OfferResponse response(UUID userId, LockedOffer offer) {
		return new OfferResponse(offer.id(), offer.distanceMeters(), offer.sentAt(), offer.expiresAt(),
				jobRepository.findForOperator(offer.jobId(), userId).orElseThrow());
	}

	private record OfferRow(UUID id, UUID jobId, int distanceMeters, Instant sentAt, Instant expiresAt) {
	}

	private record LockedOffer(UUID id, UUID jobId, UUID operatorId, String status, int distanceMeters,
			Instant sentAt, Instant expiresAt) {
	}
}
