package com.titandev.runtime.domain;

/**
 * Live trip motion and halt state machine states.
 */
public enum TripState {
    MOVING,
    BOARDING_DWELL,
    TRAFFIC_BLOCK,
    CREEPING_CONGESTION,
    ARRIVED
}
