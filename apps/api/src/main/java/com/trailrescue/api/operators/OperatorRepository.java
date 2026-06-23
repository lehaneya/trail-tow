package com.trailrescue.api.operators;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OperatorRepository extends JpaRepository<OperatorEntity, UUID> {
}
