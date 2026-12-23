package com.titandev.runtime.permission;

/**
 * Pure-Java decision helpers for the live-tracking permission flow.
 *
 * <p>Live tracking is user-started and only needs precise foreground location while the app is
 * recording. Background location is never part of this flow (it belongs only to the separately
 * opt-in automatic journey suggestion feature).</p>
 */
public final class TrackingPermissionPolicy {

    public enum ForegroundOutcome {
        GRANTED,
        APPROXIMATE_ONLY,
        DENIED_CAN_ASK,
        DENIED_PERMANENTLY
    }

    private TrackingPermissionPolicy() {
    }

    /**
     * Evaluates the foreground location result. Precise (fine) location is required because route
     * stop matching uses a narrow geofence; approximate-only location is reported separately so the
     * UI can explain the difference instead of silently failing to match stops.
     */
    public static ForegroundOutcome evaluateForeground(
            boolean fineGranted,
            boolean coarseGranted,
            boolean fineRationale,
            boolean coarseRationale) {
        if (fineGranted) {
            return ForegroundOutcome.GRANTED;
        }
        if (coarseGranted) {
            return ForegroundOutcome.APPROXIMATE_ONLY;
        }
        if (fineRationale || coarseRationale) {
            return ForegroundOutcome.DENIED_CAN_ASK;
        }
        return ForegroundOutcome.DENIED_PERMANENTLY;
    }

    public static boolean canStartTracking(boolean fineGranted, boolean locationServicesEnabled) {
        return fineGranted && locationServicesEnabled;
    }

    /**
     * User-started live tracking is foreground-only and must never request background location.
     */
    public static boolean requiresBackgroundLocationForLiveTracking() {
        return false;
    }

    /**
     * Background location belongs only to the explicitly opt-in automatic journey suggestion
     * feature, never to a normal live trip.
     */
    public static boolean requiresBackgroundLocationForAutoDetection() {
        return true;
    }

    /**
     * Activity recognition belongs only to the explicitly opt-in automatic journey suggestion
     * feature, never to a normal live trip.
     */
    public static boolean requiresActivityRecognitionForAutoDetection() {
        return true;
    }

    /**
     * Automatic detection is usable only when the user explicitly opted in and all of its
     * extra permissions (activity recognition, foreground and background location) are granted.
     */
    public static boolean isAutoDetectionOptInSatisfied(
            boolean featureEnabled,
            boolean explicitOptIn,
            boolean activityRecognitionGranted,
            boolean foregroundLocationGranted,
            boolean backgroundLocationGranted) {
        return requiresActivityRecognitionForAutoDetection()
                && requiresBackgroundLocationForAutoDetection()
                && featureEnabled
                && explicitOptIn
                && activityRecognitionGranted
                && foregroundLocationGranted
                && backgroundLocationGranted;
    }

    public static boolean shouldRequestNotification(boolean notificationGranted) {
        return !notificationGranted;
    }
}
