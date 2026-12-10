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
		UUID operatorId) {

	public record LocationView(double latitude, double longitude, Double accuracyMeters) {
	}

	public record RiderContactView(String fullName, String phone, String emergencyContactName,
			String emergencyContactPhone) {
	}
}
