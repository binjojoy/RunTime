package com.titandev.runtime.domain;

/**
 * Explicit lifecycle state of a recorded journey.
 * Only {@link #COMPLETED} journeys may appear in completed history or feed ETA learning.
 */
public enum JourneyStatus {
    PENDING_LOCATION_VERIFICATION,
    WAITING_AT_ORIGIN,
    WAITING_FOR_DEPARTURE,
    ACTIVE,
    PAUSED,
    INTERRUPTED,
    COMPLETED,
    CANCELLED;

    /**
     * True while a journey is still in progress or waiting to begin and can be recovered.
     */
    public boolean isRecoverable() {
        return this == PENDING_LOCATION_VERIFICATION
                || this == WAITING_AT_ORIGIN
                || this == WAITING_FOR_DEPARTURE
                || this == ACTIVE
                || this == PAUSED;
    }

    public boolean isTerminal() {
        return !isRecoverable();
    }

    public boolean isHistoryEligible() {
        return this == COMPLETED;
    }
}
