package com.trailrescue.api.operators;

import java.time.Instant;
import java.util.UUID;

import com.trailrescue.api.users.UserEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "operators")
public class OperatorEntity {

	@Id
	private UUID id;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, unique = true)
	private UserEntity user;

	@Column(name = "business_name", nullable = false)
	private String businessName;

	@Column(name = "contact_name", nullable = false)
	private String contactName;

	@Column(nullable = false)
	private String phone;

	@Column(name = "region_code", nullable = false)
	private String regionCode;

	@Enumerated(EnumType.STRING)
	@Column(name = "verification_status", nullable = false)
	private OperatorStatus verificationStatus;

	@Enumerated(EnumType.STRING)
	@Column(name = "availability_status", nullable = false)
	private AvailabilityStatus availabilityStatus;

	@Column(name = "stripe_account_id")
	private String stripeAccountId;

	@Column(name = "stripe_charges_enabled", nullable = false)
	private boolean stripeChargesEnabled;

	@Column(name = "stripe_payouts_enabled", nullable = false)
	private boolean stripePayoutsEnabled;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected OperatorEntity() {
	}

	public OperatorEntity(UUID id, UserEntity user, String businessName, String contactName, String phone,
			String regionCode, Instant createdAt) {
		this.id = id;
		this.user = user;
		this.businessName = businessName;
		this.contactName = contactName;
		this.phone = phone;
		this.regionCode = regionCode;
		this.verificationStatus = OperatorStatus.PENDING;
		this.availabilityStatus = AvailabilityStatus.OFFLINE;
		this.createdAt = createdAt;
		this.updatedAt = createdAt;
	}
}
