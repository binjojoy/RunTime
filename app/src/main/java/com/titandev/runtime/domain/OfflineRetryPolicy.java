package com.titandev.runtime.domain;

/**
 * Pure-Java decision rules for recovering a failed map search/route fetch when connectivity
 * returns. Retries only happen after an offline failure and only when no request is already in
 * flight, so the UI never loops or double-fires requests.
 */
public final class OfflineRetryPolicy {

    private OfflineRetryPolicy() {
    }

    public static boolean isOfflineStatus(boolean networkOfflineStatus) {
        return networkOfflineStatus;
    }

    public static boolean shouldAutoRetry(
            boolean lastFailureWasOffline,
            boolean networkOnline,
            boolean requestInFlight,
            boolean hasPendingAction) {
        return lastFailureWasOffline && networkOnline && !requestInFlight && hasPendingAction;
    }
}
