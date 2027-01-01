package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;

/**
 * Small result boundary around Google Play Services activity/location registration so the
 * detection state machine can be verified without live Play Services.
 */
public final class JourneyDetectionRegistrationResult {

    public enum Status {
        SUCCESS,
        PLAY_SERVICES_UNAVAILABLE,
        PERMISSION_DENIED,
        FAILURE
    }

    @NonNull
    public final Status status;

    public JourneyDetectionRegistrationResult(@NonNull Status status) {
        this.status = status;
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS;
    }

    @NonNull
    public static JourneyDetectionRegistrationResult success() {
        return new JourneyDetectionRegistrationResult(Status.SUCCESS);
    }

    @NonNull
    public static JourneyDetectionRegistrationResult failure() {
        return new JourneyDetectionRegistrationResult(Status.FAILURE);
    }

    @NonNull
    public static JourneyDetectionRegistrationResult playServicesUnavailable() {
        return new JourneyDetectionRegistrationResult(Status.PLAY_SERVICES_UNAVAILABLE);
    }

    @NonNull
    public static JourneyDetectionRegistrationResult permissionDenied() {
        return new JourneyDetectionRegistrationResult(Status.PERMISSION_DENIED);
    }
}
