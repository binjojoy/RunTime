package com.titandev.runtime.domain;

/**
 * Reason for a stationary halt recorded in stop time logs.
 *
 * <p>{@link #TRAFFIC_BLOCK} is reserved for confirmed traffic delay backed by trustworthy
 * evidence. A GPS-only stationary reading is classified as {@link #UNEXPECTED_HALT} or
 * {@link #BOARDING_DWELL}, never as traffic.</p>
 */
public enum HaltReason {
    NONE,
    BOARDING_DWELL,
    UNEXPECTED_HALT,
    TRAFFIC_BLOCK
}
