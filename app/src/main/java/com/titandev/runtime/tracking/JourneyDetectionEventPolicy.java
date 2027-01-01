package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure event-ordering guards for automatic journey detection intents.
 */
public final class JourneyDetectionEventPolicy {

    private JourneyDetectionEventPolicy() {
    }

    public static boolean shouldStartInVehicleSession(
            @Nullable JourneyDetectionSessionStore.Session session) {
        return session == null;
    }

    public static boolean shouldIgnoreInVehicleExit(
            @NonNull JourneyDetectionSessionStore.Session session,
            long exitEventTimeMillis) {
        return exitEventTimeMillis < session.inVehicleEnterMillis;
    }

    public static boolean shouldIgnoreActivityEventForSession(
            @NonNull JourneyDetectionSessionStore.Session session,
            long eventTimeMillis) {
        return eventTimeMillis < session.inVehicleEnterMillis;
    }

    public static boolean isTimeoutForSession(
            @Nullable JourneyDetectionSessionStore.Session session,
            long expectedSessionStartedAtMillis) {
        if (session == null) {
            return false;
        }
        if (expectedSessionStartedAtMillis <= 0L) {
            return true;
        }
        return session.startedAtMillis == expectedSessionStartedAtMillis;
    }
}
