package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;

/**
 * Injectable registration boundary for Play Services activity transitions and fused location
 * updates used only by opt-in automatic journey suggestions.
 */
public interface JourneyDetectionRegistrationAdapter {

    interface Callback {
        void onResult(@NonNull JourneyDetectionRegistrationResult result);
    }

    void registerActivityTransitions(@NonNull Callback callback);

    void unregisterActivityTransitions();

    void registerLocationUpdates(@NonNull Callback callback);

    void unregisterLocationUpdates();
}
