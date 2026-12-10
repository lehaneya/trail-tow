package com.trailrescue.api.operators;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import com.trailrescue.api.users.UserEntity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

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

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "operator_capabilities", joinColumns = @JoinColumn(name = "operator_id"))
	@Enumerated(EnumType.STRING)
	@Column(name = "capability", nullable = false, columnDefinition = "text")
	private Set<OperatorCapability> capabilities = new LinkedHashSet<>();

	@Column(name = "max_recovery_distance_km")
	private Integer maxRecoveryDistanceKmFromTrailhead;

	@Column(name = "base_rate_cents_per_hour")
	private Integer baseRateCentsPerHour;

	@Column(length = 3, columnDefinition = "char(3)")
	@JdbcTypeCode(SqlTypes.CHAR)
	private String currency;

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

	public UUID getId() {
		return id;
	}

	public UserEntity getUser() {
		return user;
	}

	public String getBusinessName() {
		return businessName;
	}

	public String getContactName() {
		return contactName;
	}

	public String getPhone() {
		return phone;
	}

	public String getRegionCode() {
		return regionCode;
	}

	public OperatorStatus getVerificationStatus() {
		return verificationStatus;
	}

	public AvailabilityStatus getAvailabilityStatus() {
		return availabilityStatus;
	}

	public boolean isStripeChargesEnabled() {
		return stripeChargesEnabled;
	}

	public boolean isStripePayoutsEnabled() {
		return stripePayoutsEnabled;
	}

	public Set<OperatorCapability> getCapabilities() {
		return Set.copyOf(capabilities);
	}

	public Integer getMaxRecoveryDistanceKmFromTrailhead() {
		return maxRecoveryDistanceKmFromTrailhead;
	}

	public Integer getBaseRateCentsPerHour() {
		return baseRateCentsPerHour;
	}

	public String getCurrency() {
		return currency;
	}

	public void updateProfile(String businessName, String contactName, String phone, String regionCode,
			Instant updatedAt) {
		this.businessName = businessName.trim();
		this.contactName = contactName.trim();
		this.phone = phone.trim();
		this.regionCode = regionCode.trim();
		this.user.updateProfile(contactName, phone, updatedAt);
		this.updatedAt = updatedAt;
	}

	public void updateCapabilities(Set<OperatorCapability> capabilities, Integer maxRecoveryDistanceKmFromTrailhead,
			Integer baseRateCentsPerHour, String currency, Instant updatedAt) {
		this.capabilities.clear();
		this.capabilities.addAll(capabilities);
		this.maxRecoveryDistanceKmFromTrailhead = maxRecoveryDistanceKmFromTrailhead;
		this.baseRateCentsPerHour = baseRateCentsPerHour;
		this.currency = currency;
		this.updatedAt = updatedAt;
	}

	public void updateAvailability(AvailabilityStatus availabilityStatus, Instant updatedAt) {
		this.availabilityStatus = availabilityStatus;
		this.updatedAt = updatedAt;
	}

	public void review(OperatorStatus verificationStatus, Instant updatedAt) {
		this.verificationStatus = verificationStatus;
		if (verificationStatus != OperatorStatus.APPROVED) {
			this.availabilityStatus = AvailabilityStatus.OFFLINE;
		}
		this.updatedAt = updatedAt;
	}
}
