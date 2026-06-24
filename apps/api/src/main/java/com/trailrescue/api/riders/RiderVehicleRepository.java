package com.trailrescue.api.riders;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RiderVehicleRepository extends JpaRepository<RiderVehicleEntity, UUID> {

	List<RiderVehicleEntity> findAllByRiderIdOrderByCreatedAtAsc(UUID riderId);

	Optional<RiderVehicleEntity> findByIdAndRiderId(UUID id, UUID riderId);
}
