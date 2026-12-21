package com.titandev.runtime.domain;

/**
 * Live trip motion and halt state machine states.
 */
public enum TripState {
    /**
     * Location/departure is not yet verified; no movement or halt timers are running.
     */
    WAITING,
    MOVING,
    BOARDING_DWELL,
    TRAFFIC_BLOCK,
    CREEPING_CONGESTION,
    ARRIVED
}
