package com.trailrescue.api.satellite;

public class SatelliteSmsDeliveryException extends RuntimeException {

	public SatelliteSmsDeliveryException(String message) {
		super(message);
	}

	public SatelliteSmsDeliveryException(String message, Throwable cause) {
		super(message, cause);
	}
}
