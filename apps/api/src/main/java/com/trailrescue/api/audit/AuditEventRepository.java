package com.trailrescue.api.audit;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditEventRepository extends JpaRepository<AuditEventEntity, UUID> {

	List<AuditEventEntity> findAllByEntityTypeAndEntityIdOrderByCreatedAtAsc(String entityType, UUID entityId);
}
