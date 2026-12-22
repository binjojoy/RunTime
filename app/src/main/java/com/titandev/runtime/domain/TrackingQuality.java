package com.titandev.runtime.domain;

/**
 * Signal/route quality layer for a live tracking session, separate from {@link TripState}
 * (motion condition) and {@link JourneyStatus} (journey lifecycle).
 */
public enum TrackingQuality {
    /**
     * Accepted, fresh, route-consistent GPS fixes are available.
     */
    OK,
    /**
     * Recent fixes were stale, invalid, inaccurate or absent (signal loss/long update gap).
     */
    GPS_UNAVAILABLE,
    /**
     * Accepted fixes are consistently outside the route corridor.
     */
    OFF_ROUTE,
    /**
     * Route position was lost/jumped and candidate rejoin fixes are still being confirmed.
     */
    RECOVERY_PENDING
}
