package com.trailrescue.api.operators;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

import com.trailrescue.api.common.ApiException;
import com.trailrescue.api.dispatch.DispatchProperties;
import com.trailrescue.api.operators.OperatorController.OperatorProfileResponse;
import com.trailrescue.api.operators.OperatorController.ReadinessResponse;
import com.trailrescue.api.operators.OperatorController.UpdateCapabilitiesRequest;
import com.trailrescue.api.operators.OperatorController.UpdateOperatorProfileRequest;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OperatorService {

	private final OperatorRepository operatorRepository;
	private final OperatorDispatchReadinessRepository dispatchReadinessRepository;
	private final DispatchProperties dispatchProperties;
	private final Clock clock = Clock.systemUTC();

	public OperatorService(OperatorRepository operatorRepository,
			OperatorDispatchReadinessRepository dispatchReadinessRepository,
			DispatchProperties dispatchProperties) {
		this.operatorRepository = operatorRepository;
		this.dispatchReadinessRepository = dispatchReadinessRepository;
		this.dispatchProperties = dispatchProperties;
	}

	@Transactional(readOnly = true)
	public OperatorProfileResponse getProfile(UUID userId) {
		return response(requireOperator(userId));
	}

	@Transactional
	public OperatorProfileResponse updateProfile(UUID userId, UpdateOperatorProfileRequest request) {
		OperatorEntity operator = requireOperator(userId);
		operator.updateProfile(request.businessName(), request.contactName(), request.phone(),
				request.regionCode().toUpperCase(Locale.ROOT), clock.instant());
		return response(operator);
	}

	@Transactional
	public OperatorProfileResponse updateCapabilities(UUID userId, UpdateCapabilitiesRequest request) {
		OperatorEntity operator = requireOperator(userId);
		operator.updateCapabilities(request.capabilities(), request.maxRecoveryDistanceKmFromTrailhead(),
				request.baseRateCentsPerHour(), request.currency().toUpperCase(Locale.ROOT), clock.instant());
		return response(operator);
	}

	@Transactional
	public OperatorProfileResponse updateAvailability(UUID userId, AvailabilityStatus status) {
		OperatorEntity operator = requireOperator(userId);
		if (status == AvailabilityStatus.ONLINE && !readiness(operator).readyToGoOnline()) {
			throw new ApiException(HttpStatus.CONFLICT, "OPERATOR_NOT_READY",
					"Operator must complete all readiness requirements before going online.");
		}
		operator.updateAvailability(status, clock.instant());
		return response(operator);
	}

	private OperatorProfileResponse response(OperatorEntity operator) {
		return new OperatorProfileResponse(
				operator.getId(),
				operator.getUser().getEmail(),
				operator.getBusinessName(),
				operator.getContactName(),
				operator.getPhone(),
				operator.getRegionCode(),
				operator.getVerificationStatus(),
				operator.getAvailabilityStatus(),
				operator.getCapabilities(),
				operator.getMaxRecoveryDistanceKmFromTrailhead(),
				operator.getBaseRateCentsPerHour(),
				operator.getCurrency(),
				readiness(operator));
	}

	private ReadinessResponse readiness(OperatorEntity operator) {
		boolean profileComplete = !operator.getBusinessName().isBlank()
				&& !operator.getContactName().isBlank()
				&& !operator.getPhone().isBlank()
				&& !operator.getRegionCode().isBlank();
		boolean capabilitiesComplete = !operator.getCapabilities().isEmpty()
				&& operator.getMaxRecoveryDistanceKmFromTrailhead() != null
				&& operator.getBaseRateCentsPerHour() != null
				&& operator.getCurrency() != null;
		boolean approved = operator.getVerificationStatus() == OperatorStatus.APPROVED;
		boolean paymentsReady = operator.isStripeChargesEnabled() && operator.isStripePayoutsEnabled();
		boolean serviceZoneReady = dispatchReadinessRepository.hasActiveServiceZone(operator.getId());
		boolean locationReady = dispatchReadinessRepository.hasDispatchReadyLocation(operator.getId(),
				clock.instant().minus(dispatchProperties.locationMaxAge()),
				dispatchProperties.locationMaxAccuracyMeters());
		var missing = new ArrayList<String>();
		if (!profileComplete) {
			missing.add("PROFILE");
		}
		if (!capabilitiesComplete) {
			missing.add("CAPABILITIES");
		}
		if (!approved) {
			missing.add("ADMIN_APPROVAL");
		}
		if (!paymentsReady) {
			missing.add("PAYMENTS");
		}
		if (!serviceZoneReady) {
			missing.add("SERVICE_ZONE");
		}
		if (!locationReady) {
			missing.add("CURRENT_LOCATION");
		}
		return new ReadinessResponse(profileComplete, capabilitiesComplete, approved, paymentsReady,
				serviceZoneReady, locationReady,
				missing.isEmpty(), missing);
	}

	private OperatorEntity requireOperator(UUID userId) {
		return operatorRepository.findByUserId(userId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OPERATOR_PROFILE_NOT_FOUND",
						"Operator profile was not found."));
	}
}
