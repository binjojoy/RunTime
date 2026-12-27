package com.titandev.runtime.ui.timeline;

import androidx.annotation.NonNull;

/**
 * Pure gauge math shared by {@link SpeedGaugeView} and JVM unit tests.
 * Mirrors the authoritative 72dp / r=26 / 240-degree SVG gauge geometry.
 */
final class SpeedGaugeMath {

    static final double ARC_LENGTH = 108.91;
    static final double MAX_DISPLAY_KMH = 100.0;
    static final double MIN_ANGLE_DEG = -120.0;
    static final double ANGLE_SWEEP_DEG = 240.0;

    private SpeedGaugeMath() {
    }

    static boolean hasValidSpeed(boolean sessionActive, boolean paused, double speedKmh) {
        return sessionActive && !paused && Double.isFinite(speedKmh) && speedKmh >= 0.0;
    }

    static double clampSpeed(double speedKmh) {
        if (!Double.isFinite(speedKmh)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(MAX_DISPLAY_KMH, speedKmh));
    }

    /** stroke-dashoffset: full arc length at 0 km/h, 0 at >= 100 km/h. */
    static double strokeDashOffset(double speedKmh) {
        double clamped = clampSpeed(speedKmh);
        return ARC_LENGTH * (1.0 - clamped / MAX_DISPLAY_KMH);
    }

    /** Needle rotation in degrees: -120 at 0 km/h, +120 at >= 100 km/h. */
    static double needleAngleDeg(double speedKmh) {
        double clamped = clampSpeed(speedKmh);
        return MIN_ANGLE_DEG + (clamped / MAX_DISPLAY_KMH) * ANGLE_SWEEP_DEG;
    }

    /**
     * Frame-rate independent exponential approach used for continuous gauge motion.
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

    @NonNull
    static String valueText(boolean available, double speedKmh) {
        if (!available) {
            return "--";
        }
        return String.valueOf(Math.round(clampSpeed(speedKmh)));
    }
}
