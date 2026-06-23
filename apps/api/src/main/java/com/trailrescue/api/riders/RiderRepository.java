package com.trailrescue.api.riders;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RiderRepository extends JpaRepository<RiderEntity, UUID> {
}
