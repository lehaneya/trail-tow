package com.trailrescue.api.riders;

import java.time.Instant;
import java.util.UUID;

import com.trailrescue.api.users.UserEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "riders")
public class RiderEntity {

	@Id
	private UUID id;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, unique = true)
	private UserEntity user;

	@Column(name = "emergency_contact_name")
	private String emergencyContactName;

	@Column(name = "emergency_contact_phone")
	private String emergencyContactPhone;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected RiderEntity() {
	}

	public RiderEntity(UUID id, UserEntity user, Instant createdAt) {
		this.id = id;
		this.user = user;
		this.createdAt = createdAt;
		this.updatedAt = createdAt;
	}

	public UUID getId() {
		return id;
	}

	public UserEntity getUser() {
		return user;
	}

	public String getEmergencyContactName() {
		return emergencyContactName;
	}

	public String getEmergencyContactPhone() {
		return emergencyContactPhone;
	}

	public void updateProfile(String fullName, String phone, String emergencyContactName,
			String emergencyContactPhone, Instant updatedAt) {
		user.updateProfile(fullName, phone, updatedAt);
		this.emergencyContactName = trimToNull(emergencyContactName);
		this.emergencyContactPhone = trimToNull(emergencyContactPhone);
		this.updatedAt = updatedAt;
	}

	private static String trimToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
