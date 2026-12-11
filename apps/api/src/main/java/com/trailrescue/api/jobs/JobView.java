package com.trailrescue.api.jobs;

import java.time.Instant;
import java.util.UUID;

import com.trailrescue.api.riders.VehicleType;

public record JobView(
		UUID jobId,
		String publicReference,
		JobStatus status,
		JobOrigin origin,
		UUID vehicleId,
		VehicleType vehicleType,
		SituationType situationType,
		String notes,
		LocationView location,
		RiderContactView riderContact,
		Instant requestedAt,
		Instant acceptedAt,
		Instant enRouteAt,
		Instant arrivedAt,
		Instant completedAt,
		String completionNotes,
		UUID operatorId,
		TrackingView tracking) {

	public JobView withTracking(TrackingView value) {
		return new JobView(jobId, publicReference, status, origin, vehicleId, vehicleType, situationType, notes,
				location, riderContact, requestedAt, acceptedAt, enRouteAt, arrivedAt, completedAt, completionNotes,
				operatorId, value);
	}

	public record LocationView(double latitude, double longitude, Double accuracyMeters) {
	}

	public record RiderContactView(String fullName, String phone, String emergencyContactName,
			String emergencyContactPhone) {
	}

	/**
	 * Assigned-operator progress visible only to the assigned rider while the job is ACCEPTED, EN_ROUTE or
	 * ARRIVED.
	 */
	public record TrackingView(
			String operatorDisplayName,
			String operatorPhone,
			OperatorLocationView latestLocation,
			boolean stale,
			Integer etaMinutes,
			boolean etaApproximate) {
	}

	public record OperatorLocationView(double latitude, double longitude, Double accuracyMeters,
			Instant capturedAt) {
	}
}
