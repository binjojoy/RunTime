package com.titandev.runtime.domain;

/**
 * Decides when a live tracking session should persist a telemetry sample.
 * Keeps data useful for journey analytics while avoiding storage of raw GPS fixes.
 */
public final class TelemetrySampler {

    public static final long MIN_SAMPLE_INTERVAL_MILLIS = 15_000L;
    public static final long MAX_SAMPLE_INTERVAL_MILLIS = 60_000L;
    public static final double MIN_DISTANCE_DELTA_KM = 0.10;
    public static final double MIN_SPEED_CHANGE_KMH = 20.0;

    private boolean hasSample = false;
    private long lastSampleTimeMillis = 0L;
    private double lastDistanceKm = 0.0;
    private double lastSpeedKmh = 0.0;
    private int lastStopIndex = -1;

    /**
     * @param force true for important state transitions (arrival, pause, stop, status change)
     */
    public boolean shouldSample(
            long nowMillis,
            double distanceAlongRouteKm,
            double speedKmh,
            int nearestStopIndex,
            boolean force) {
        double safeDistance = Math.max(0.0, distanceAlongRouteKm);
        double safeSpeed = Math.max(0.0, speedKmh);

        if (force) {
            record(nowMillis, safeDistance, safeSpeed, nearestStopIndex);
            return true;
        }
        if (!hasSample) {
            record(nowMillis, safeDistance, safeSpeed, nearestStopIndex);
            return true;
        }
        long elapsedMillis = nowMillis - lastSampleTimeMillis;
        if (elapsedMillis < MIN_SAMPLE_INTERVAL_MILLIS) {
            return false;
        }
        boolean movedEnough = Math.abs(safeDistance - lastDistanceKm) >= MIN_DISTANCE_DELTA_KM;
        boolean speedChanged = Math.abs(safeSpeed - lastSpeedKmh) >= MIN_SPEED_CHANGE_KMH;
        boolean stopChanged = nearestStopIndex >= 0 && nearestStopIndex != lastStopIndex;
        boolean maxIntervalReached = elapsedMillis >= MAX_SAMPLE_INTERVAL_MILLIS;

        if (movedEnough || speedChanged || stopChanged || maxIntervalReached) {
            record(nowMillis, safeDistance, safeSpeed, nearestStopIndex);
            return true;
        }
        return false;
    }

    private void record(long nowMillis, double distanceKm, double speedKmh, int stopIndex) {
        hasSample = true;
        lastSampleTimeMillis = nowMillis;
        lastDistanceKm = distanceKm;
        lastSpeedKmh = speedKmh;
        lastStopIndex = stopIndex;
    }

    public long getLastSampleTimeMillis() {
        return lastSampleTimeMillis;
    }

    /**
     * Clears sampler state so a new tracking session starts with a fresh baseline.
     */
    public void reset() {
        hasSample = false;
        lastSampleTimeMillis = 0L;
        lastDistanceKm = 0.0;
        lastSpeedKmh = 0.0;
        lastStopIndex = -1;
    }
}
