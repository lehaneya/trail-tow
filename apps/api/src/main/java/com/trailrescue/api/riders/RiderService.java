package com.trailrescue.api.riders;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.riders.RiderController.RiderProfileResponse;
import com.trailrescue.api.riders.RiderController.UpdateRiderProfileRequest;
import com.trailrescue.api.riders.RiderController.VehicleRequest;
import com.trailrescue.api.riders.RiderController.VehicleResponse;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RiderService {

	private final RiderRepository riderRepository;
	private final RiderVehicleRepository vehicleRepository;
	private final Clock clock = Clock.systemUTC();

	public RiderService(RiderRepository riderRepository, RiderVehicleRepository vehicleRepository) {
		this.riderRepository = riderRepository;
		this.vehicleRepository = vehicleRepository;
	}

	@Transactional(readOnly = true)
	public RiderProfileResponse getProfile(UUID userId) {
		RiderEntity rider = requireRider(userId);
		return response(rider);
	}

	@Transactional
	public RiderProfileResponse updateProfile(UUID userId, UpdateRiderProfileRequest request) {
		RiderEntity rider = requireRider(userId);
		rider.updateProfile(request.fullName(), request.phone(), request.emergencyContactName(),
				request.emergencyContactPhone(), clock.instant());
		return response(rider);
	}

	@Transactional
	public VehicleResponse createVehicle(UUID userId, VehicleRequest request) {
		RiderEntity rider = requireRider(userId);
		Instant now = clock.instant();
		return vehicleResponse(vehicleRepository.save(new RiderVehicleEntity(
				UUID.randomUUID(), rider, request.type(), request.make(), request.model(), request.year(),
				request.color(), request.notes(), now)));
	}

	@Transactional
	public VehicleResponse updateVehicle(UUID userId, UUID vehicleId, VehicleRequest request) {
		RiderEntity rider = requireRider(userId);
		RiderVehicleEntity vehicle = vehicleRepository.findByIdAndRiderId(vehicleId, rider.getId())
				.orElseThrow(this::vehicleNotFound);
		vehicle.update(request.type(), request.make(), request.model(), request.year(), request.color(),
				request.notes(), clock.instant());
		return vehicleResponse(vehicle);
	}

	@Transactional
	public void deleteVehicle(UUID userId, UUID vehicleId) {
		RiderEntity rider = requireRider(userId);
		RiderVehicleEntity vehicle = vehicleRepository.findByIdAndRiderId(vehicleId, rider.getId())
				.orElseThrow(this::vehicleNotFound);
		vehicleRepository.delete(vehicle);
	}

	private RiderProfileResponse response(RiderEntity rider) {
		List<VehicleResponse> vehicles = vehicleRepository.findAllByRiderIdOrderByCreatedAtAsc(rider.getId())
				.stream()
				.map(this::vehicleResponse)
				.toList();
		return new RiderProfileResponse(rider.getUser().getEmail(), rider.getUser().getFullName(),
				rider.getUser().getPhone(), rider.getEmergencyContactName(), rider.getEmergencyContactPhone(),
				vehicles);
	}

	private VehicleResponse vehicleResponse(RiderVehicleEntity vehicle) {
		return new VehicleResponse(vehicle.getId(), vehicle.getType(), vehicle.getMake(), vehicle.getModel(),
				vehicle.getYear(), vehicle.getColor(), vehicle.getNotes());
	}

	private RiderEntity requireRider(UUID userId) {
		return riderRepository.findByUserId(userId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RIDER_PROFILE_NOT_FOUND",
						"Rider profile was not found."));
	}

	private ApiException vehicleNotFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "RIDER_VEHICLE_NOT_FOUND", "Rider vehicle was not found.");
	}
}
