package com.trailrescue.api.jobs;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;

import com.trailrescue.api.dispatch.DispatchProperties;
import com.trailrescue.api.jobs.JobView.OperatorLocationView;
import com.trailrescue.api.jobs.JobView.TrackingView;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Builds the rider-only tracking block. Callers must only invoke this for the assigned rider's view.
 * Operator coordinates are sensitive and must never be logged.
 */
@Service
public class JobTrackingService {

	static final Set<JobStatus> TRACKED_STATUSES = Set.of(JobStatus.ACCEPTED, JobStatus.EN_ROUTE, JobStatus.ARRIVED);

	private static final Logger log = LoggerFactory.getLogger(JobTrackingService.class);

	private final JobRepository jobRepository;
	private final DispatchProperties dispatchProperties;
	private final TrackingProperties trackingProperties;
	private final Clock clock = Clock.systemUTC();

	public JobTrackingService(JobRepository jobRepository, DispatchProperties dispatchProperties,
			TrackingProperties trackingProperties) {
		this.jobRepository = jobRepository;
		this.dispatchProperties = dispatchProperties;
		this.trackingProperties = trackingProperties;
	}

	public JobView withRiderTracking(JobView view) {
		if (view.operatorId() == null || !TRACKED_STATUSES.contains(view.status())) {
			return view.withTracking(null);
		}
		return jobRepository.findTrackingSource(view.jobId())
				.map(source -> view.withTracking(build(view, source, clock.instant())))
				.orElseGet(() -> view.withTracking(null));
	}

	public boolean isStale(Instant capturedAt, Instant now) {
		return capturedAt == null || capturedAt.isBefore(now.minus(dispatchProperties.locationMaxAge()));
	}

	/**
	 * Location is shared with the rider only when it is fresh and was received by the server after the operator
	 * accepted this job (never a pre-acceptance position such as a home base). The post-acceptance check uses
	 * server receipt time (operator_locations.updated_at), not the client-supplied capturedAt; freshness uses
	 * capturedAt capped at server receipt time so a future-skewed client clock cannot extend it. Coordinates are
	 * rounded to 3 decimals (~100 m) and accuracy is withheld. ETA uses the precise stored point server-side.
	 */
	private TrackingView build(JobView view, JobRepository.TrackingSource source, Instant now) {
		Instant effectiveCapturedAt = source.capturedAt() == null || source.receivedAt() == null ? null
				: source.capturedAt().isAfter(source.receivedAt()) ? source.receivedAt() : source.capturedAt();
		boolean shareable = effectiveCapturedAt != null && source.latitude() != null && source.longitude() != null
				&& !isStale(effectiveCapturedAt, now)
				&& view.acceptedAt() != null && !source.receivedAt().isBefore(view.acceptedAt());
		if (!shareable) {
			return new TrackingView(source.operatorName(), source.operatorPhone(), null, true, null, true);
		}
		Integer eta = null;
		try {
			eta = EtaEstimator.etaMinutes(source.latitude(), source.longitude(),
					view.location().latitude(), view.location().longitude(),
					trackingProperties.assumedSpeedKmh());
		}
		catch (RuntimeException exception) {
			// ETA is best-effort and must never fail a read; do not log coordinates.
			log.warn("Approximate ETA calculation failed for job {}", view.jobId());
		}
		OperatorLocationView location = new OperatorLocationView(roundForRider(source.latitude()),
				roundForRider(source.longitude()), null, effectiveCapturedAt);
		return new TrackingView(source.operatorName(), source.operatorPhone(), location, false, eta, true);
	}

	static double roundForRider(double coordinate) {
		return Math.round(coordinate * 1000.0) / 1000.0;
	}
}
