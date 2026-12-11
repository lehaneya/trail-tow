package com.trailrescue.api.jobs;

/**
 * Pure, provider-free approximate ETA: straight-line (haversine) distance at an assumed average speed,
 * rounded up to the nearest 5 minutes with a 5 minute minimum. Never throws; returns null when inputs
 * cannot produce a meaningful estimate.
 */
public final class EtaEstimator {

	static final double EARTH_RADIUS_KM = 6371.0088;
	static final int ROUNDING_MINUTES = 5;
	static final int MAX_ETA_MINUTES = 7 * 24 * 60;

	private EtaEstimator() {
	}

	public static double haversineKm(double fromLatitude, double fromLongitude, double toLatitude,
			double toLongitude) {
		double deltaLatitude = Math.toRadians(toLatitude - fromLatitude);
		double deltaLongitude = Math.toRadians(toLongitude - fromLongitude);
		double a = Math.sin(deltaLatitude / 2) * Math.sin(deltaLatitude / 2)
				+ Math.cos(Math.toRadians(fromLatitude)) * Math.cos(Math.toRadians(toLatitude))
						* Math.sin(deltaLongitude / 2) * Math.sin(deltaLongitude / 2);
		double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
		return EARTH_RADIUS_KM * c;
	}

	public static Integer etaMinutes(double distanceKm, double speedKmh) {
		if (!Double.isFinite(distanceKm) || distanceKm < 0 || !Double.isFinite(speedKmh) || speedKmh <= 0) {
			return null;
		}
		double rawMinutes = Math.ceil(distanceKm / speedKmh * 60.0);
		if (!Double.isFinite(rawMinutes) || rawMinutes > MAX_ETA_MINUTES) {
			return null;
		}
		int rounded = (int) (Math.ceil(rawMinutes / ROUNDING_MINUTES) * ROUNDING_MINUTES);
		return Math.max(ROUNDING_MINUTES, rounded);
	}

	public static Integer etaMinutes(double fromLatitude, double fromLongitude, double toLatitude,
			double toLongitude, double speedKmh) {
		if (!Double.isFinite(fromLatitude) || !Double.isFinite(fromLongitude) || !Double.isFinite(toLatitude)
				|| !Double.isFinite(toLongitude)) {
			return null;
		}
		return etaMinutes(haversineKm(fromLatitude, fromLongitude, toLatitude, toLongitude), speedKmh);
	}
}
