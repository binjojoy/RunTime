package com.titandev.runtime.domain;

/**
 * Live trip motion and halt state machine states.
 *
 * <p>Lifecycle conditions such as not-started/checking-location/waiting-to-depart
 * ({@link JourneyStatus}) and signal/location quality such as GPS unavailable, off-route
 * or paused are kept in separate lifecycle/quality types and are not overloaded here.</p>
 */
public enum TripState {
    /**
     * No verified active movement is being classified yet (verifying location, waiting at
     * origin/stand, or session not active). No movement or halt timers are running.
     */
    WAITING,
    MOVING,
    /**
     * Moving at low speed while approaching the next mapped stop; not slow-moving congestion.
     */
    APPROACHING_STOP,
    BOARDING_DWELL,
    /**
     * Sustained slow movement outside stop approach. This is a GPS congestion estimate only,
     * never a confirmed traffic alert.
     */
    CREEPING_CONGESTION,
    /**
     * Prolonged stationary halt without trustworthy external traffic evidence.
     */
    UNEXPECTED_HALT,
    /**
     * Confirmed delay backed by trustworthy traffic evidence (never inferred from speed=0 alone).
     */
    TRAFFIC_BLOCK,
    /**
     * Sustained stationary near the destination; waiting for vehicle-exit evidence or explicit
     * user confirmation before completing the journey.
     */
    ARRIVAL_PENDING,
    ARRIVED
}
