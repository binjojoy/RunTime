package com.titandev.runtime.ui.timeline;

import androidx.annotation.NonNull;

/**
 * Pure-Java positioning math for the live bus marker on the vertical timeline.
 *
 * <p>The tracking snapshot's {@code currentStopIndex} names the target/current stop ahead while
 * {@code distanceAlongRouteKm} reports real progress along the saved corridor. The marker sits
 * on the segment between the previous stop and the current stop and interpolates by real
 * corridor distance so it moves continuously instead of jumping row to row.</p>
 */
final class TimelineBusPosition {

    static final class Position {
        final int fromIndex;
        final int toIndex;
        final float fraction;

        Position(int fromIndex, int toIndex, float fraction) {
            this.fromIndex = fromIndex;
            this.toIndex = toIndex;
            this.fraction = fraction;
        }
    }

    private TimelineBusPosition() {
    }

    /**
     * Fraction of a vertical rail that should be drawn green above the live bus marker.
     * Returns 0 when the marker is above the rail and 1 when it has passed the rail bottom.
     */
    static float railFillFraction(float railTop, float railBottom, float markerCenterY) {
        if (!Float.isFinite(railTop) || !Float.isFinite(railBottom)
                || !Float.isFinite(markerCenterY)) {
            return 0f;
        }
        float height = railBottom - railTop;
        if (height <= 0f) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, (markerCenterY - railTop) / height));
    }

    /**
     * Frame-rate independent exponential approach used for continuous marker motion without
     * cancelling/restarting an animation on every snapshot.
     */
    static float smoothApproach(float current, float target, float dtSeconds, float tauSeconds) {
        if (!Float.isFinite(target)) {
            return current;
        }
        if (!Float.isFinite(current)) {
            return target;
        }
        if (!(dtSeconds > 0f)) {
            return current;
        }
        float tau = tauSeconds > 0f ? tauSeconds : 0.22f;
        float step = Math.min(dtSeconds, 0.1f);
        float alpha = 1f - (float) Math.exp(-step / tau);
        return current + (target - current) * alpha;
    }

    /**
     * @param activeIndex    current stop index from the live snapshot, or negative when none.
     * @param stopDistancesKm per-stop route distance from origin in km (NaN allowed).
     * @param currentKm      real distance along route in km (NaN when unavailable).
     */
    @NonNull
    static Position compute(
            int activeIndex,
            @NonNull double[] stopDistancesKm,
            double currentKm) {
        int count = stopDistancesKm.length;
        if (count <= 0 || activeIndex < 0 || activeIndex >= count) {
            return new Position(-1, -1, 0f);
        }
        if (activeIndex == 0 || !Double.isFinite(currentKm)) {
            return new Position(activeIndex, activeIndex, 0f);
        }
        if (currentKm <= 0.0) {
            // A zero route distance on a later stop means distance is unavailable rather
            // than the bus being back at the origin; pin to the active stop honestly.
            return new Position(activeIndex, activeIndex, 0f);
        }
        int from = activeIndex - 1;
        int to = activeIndex;
        double fromKm = stopDistancesKm[from];
        double toKm = stopDistancesKm[to];
        if (!Double.isFinite(fromKm) || !Double.isFinite(toKm) || toKm <= fromKm) {
            return new Position(to, to, 0f);
        }
        double fraction = (currentKm - fromKm) / (toKm - fromKm);
        if (!Double.isFinite(fraction)) {
            fraction = 0.0;
        }
        fraction = Math.max(0.0, Math.min(1.0, fraction));
        return new Position(from, to, (float) fraction);
    }

    /**
     * Interpolates a pixel offset from the two stop-row anchor centres.
     */
    static float interpolate(float fromY, float toY, float fraction) {
        if (!Float.isFinite(fromY) || !Float.isFinite(toY)) {
            return Float.NaN;
        }
        float clamped = Float.isFinite(fraction)
                ? Math.max(0f, Math.min(1f, fraction)) : 0f;
        return fromY + (toY - fromY) * clamped;
    }
}
