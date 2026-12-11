package com.trailrescue.api.dispatch;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.trailrescue.api.jobs.JobActorType;
import com.trailrescue.api.jobs.JobStatus;
import com.trailrescue.api.jobs.JobTransitionService;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DispatchCoordinator {

	private final DispatchRepository repository;
	private final DispatchAttemptProcessor processor;
	private final Clock clock = Clock.systemUTC();

	public DispatchCoordinator(DispatchRepository repository, DispatchAttemptProcessor processor) {
		this.repository = repository;
		this.processor = processor;
	}

	@Scheduled(
			fixedDelayString = "${trailrescue.dispatch.scheduler-delay:1000}",
			initialDelayString = "${trailrescue.dispatch.scheduler-delay:1000}")
	public void processDueAttempts() {
		for (UUID attemptId : repository.findDueAttemptIds(clock.instant(), 25)) {
			processor.process(attemptId);
		}
	}
}

@Service
class DispatchAttemptProcessor {

	private final DispatchRepository repository;
	private final JobTransitionService transitionService;
	private final DispatchProperties properties;
	private final Clock clock = Clock.systemUTC();

	DispatchAttemptProcessor(DispatchRepository repository, JobTransitionService transitionService,
			DispatchProperties properties) {
		this.repository = repository;
		this.transitionService = transitionService;
		this.properties = properties;
	}

	@Transactional
	public void process(UUID attemptId) {
		// Lock order: job row first (skip if another request holds it; retried next tick), then attempt/offers.
		if (!repository.tryLockJobForAttempt(attemptId)) {
			return;
		}
		var attemptOptional = repository.lockAttempt(attemptId);
		if (attemptOptional.isEmpty()) {
			return;
		}
		var attempt = attemptOptional.get();
		Instant now = clock.instant();
		var currentOffer = repository.findCurrentOfferForJob(attempt.jobId());
		if (currentOffer.isPresent()) {
			if (currentOffer.get().expiresAt().isAfter(now)) {
				repository.reschedule(attempt.id(), currentOffer.get().expiresAt(), now);
				return;
			}
			repository.expireOffer(currentOffer.get().id(), now);
			transitionService.transition(attempt.jobId(), JobStatus.DISPATCHING,
					JobActorType.SYSTEM, null, "OFFER_TIMED_OUT", null);
		}
		else {
			transitionService.transition(attempt.jobId(), JobStatus.DISPATCHING,
					JobActorType.SYSTEM, null, "DISPATCH_STARTED", null);
		}

		if (!attempt.deadlineAt().isAfter(now)) {
			transitionService.transition(attempt.jobId(), JobStatus.NO_OPERATOR_AVAILABLE,
					JobActorType.SYSTEM, null, "DISPATCH_DEADLINE_REACHED", null);
			repository.completeAttempt(attempt.jobId(), "ESCALATED", now);
			repository.createEscalation(attempt.jobId(), now);
			return;
		}

		var candidate = repository.findCandidate(attempt.jobId(), now.minus(properties.locationMaxAge()),
				properties.locationMaxAccuracyMeters());
		if (candidate.isEmpty()) {
			Instant next = now.plus(properties.retryInterval());
			repository.reschedule(attempt.id(), next.isAfter(attempt.deadlineAt()) ? attempt.deadlineAt() : next, now);
			return;
		}

		Instant expiresAt = now.plus(properties.offerTtl());
		repository.createOffer(attempt.jobId(), candidate.get(), now, expiresAt);
		transitionService.transition(attempt.jobId(), JobStatus.OFFERED,
				JobActorType.SYSTEM, null, "OFFER_SENT", null);
		repository.reschedule(attempt.id(), expiresAt, now);
	}
}
