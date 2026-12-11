package com.trailrescue.api.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.trailrescue.api.jobs.SituationType;
import com.trailrescue.api.operators.OperatorCapability;
import com.trailrescue.api.riders.VehicleType;

import org.junit.jupiter.api.Test;

class DispatchCapabilityTests {

	@Test
	void otherVehicleRequiresFullyEquippedOperator() {
		assertThat(DispatchRepository.requiredCapabilities(VehicleType.OTHER, SituationType.OTHER))
				.containsExactlyInAnyOrder(OperatorCapability.RECOVER_MOTORCYCLE, OperatorCapability.RECOVER_ATV,
						OperatorCapability.RECOVER_UTV, OperatorCapability.RECOVER_FOUR_BY_FOUR,
						OperatorCapability.HAS_WINCH);
		// Winch requirement from situation must not be counted twice (query compares distinct counts).
		assertThat(DispatchRepository.requiredCapabilities(VehicleType.OTHER, SituationType.STUCK)).hasSize(5);
	}

	@Test
	void specificVehicleKeepsExistingRules() {
		assertThat(DispatchRepository.requiredCapabilities(VehicleType.DIRT_BIKE,
				SituationType.MECHANICAL_BREAKDOWN)).containsExactly(OperatorCapability.RECOVER_MOTORCYCLE);
		assertThat(DispatchRepository.requiredCapabilities(VehicleType.ATV, SituationType.ROLLOVER))
				.containsExactlyInAnyOrder(OperatorCapability.RECOVER_ATV, OperatorCapability.HAS_WINCH);
	}
}
