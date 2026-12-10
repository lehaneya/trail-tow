package com.trailrescue.api.operators;

import java.util.UUID;
import java.util.Optional;
import java.util.List;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OperatorRepository extends JpaRepository<OperatorEntity, UUID> {

	Optional<OperatorEntity> findByUserId(UUID userId);

	List<OperatorEntity> findAllByVerificationStatusOrderByCreatedAtAsc(OperatorStatus status);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select operator from OperatorEntity operator join fetch operator.user where operator.id = :id")
	Optional<OperatorEntity> findForUpdateById(@Param("id") UUID id);
}
