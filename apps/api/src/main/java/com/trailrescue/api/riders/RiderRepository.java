package com.trailrescue.api.riders;

import java.util.UUID;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RiderRepository extends JpaRepository<RiderEntity, UUID> {

	Optional<RiderEntity> findByUserId(UUID userId);
}
