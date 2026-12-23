package com.titandev.runtime.domain;

/**
 * Records how a recorded journey ended, independently of its lifecycle {@link JourneyStatus}.
 *
 * <p>{@link #ALIGHTED_EARLY} is stored on a completed partial journey where the rider got off
 * at an intermediate mapped stop before reaching the route's planned destination. The original
 * route destination remains preserved separately in the trip's {@code endStopId}.</p>
 */
public enum JourneyOutcome {
    DESTINATION_REACHED,
    ALIGHTED_EARLY,
    CANCELLED,
    INTERRUPTED
}
