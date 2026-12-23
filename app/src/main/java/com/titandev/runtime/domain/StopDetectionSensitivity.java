package com.titandev.runtime.domain;

/**
 * User-selectable stop detection sensitivity. Scales the configured base stop radius without
 * altering the persisted base value. Lower sensitivity uses a tighter geofence, higher a wider one.
 */
public enum StopDetectionSensitivity {
    LOW(0, 0.75),
    STANDARD(1, 1.0),
    HIGH(2, 1.25);

    public static final int DEFAULT_KEY = 1;

    public final int key;
    public final double scaleFactor;

    StopDetectionSensitivity(int key, double scaleFactor) {
        this.key = key;
        this.scaleFactor = scaleFactor;
    }

    public static StopDetectionSensitivity fromKey(int key) {
        for (StopDetectionSensitivity value : values()) {
            if (value.key == key) {
                return value;
            }
        }
        return STANDARD;
    }

    public static int clampKey(int key) {
        return Math.max(LOW.key, Math.min(HIGH.key, key));
    }

    public int scaleMeters(int baseMeters) {
        int safeBase = Math.max(20, baseMeters);
        return Math.max(20, (int) Math.round(safeBase * scaleFactor));
    }
}
