package com.trailrescue.api.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "audit_events")
public class AuditEventEntity {

	@Id
	private UUID id;

	@Column(name = "event_type", nullable = false)
	private String eventType;

	@Column(name = "actor_type", nullable = false)
	private String actorType;

	@Column(name = "actor_id")
	private UUID actorId;

	@Column(name = "entity_type", nullable = false)
	private String entityType;

	@Column(name = "entity_id", nullable = false)
	private UUID entityId;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(columnDefinition = "jsonb")
	private Map<String, Object> metadata;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected AuditEventEntity() {
	}

	public AuditEventEntity(UUID id, String eventType, String actorType, UUID actorId, String entityType,
			UUID entityId, Map<String, Object> metadata, Instant createdAt) {
		this.id = id;
		this.eventType = eventType;
		this.actorType = actorType;
		this.actorId = actorId;
		this.entityType = entityType;
		this.entityId = entityId;
		this.metadata = metadata;
		this.createdAt = createdAt;
	}

	public String getEventType() {
		return eventType;
	}

	public UUID getActorId() {
		return actorId;
	}

	public UUID getEntityId() {
		return entityId;
	}

	public Map<String, Object> getMetadata() {
		return metadata;
	}
}
