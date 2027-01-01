package com.titandev.runtime.tracking;

import android.app.PendingIntent;
import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.location.ActivityRecognition;
import com.google.android.gms.location.ActivityTransition;
import com.google.android.gms.location.ActivityTransitionRequest;
import com.google.android.gms.location.DetectedActivity;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import java.util.ArrayList;
import java.util.List;

/**
 * Real Google Play Services implementation of {@link JourneyDetectionRegistrationAdapter}.
 */
public final class PlayServicesJourneyDetectionAdapter
        implements JourneyDetectionRegistrationAdapter {

    private static final String TAG = "JourneyDetection";

    private final Context appContext;

    public PlayServicesJourneyDetectionAdapter(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
    }

    @Override
    public void registerActivityTransitions(@NonNull Callback callback) {
        if (!isPlayServicesAvailable()) {
            callback.onResult(JourneyDetectionRegistrationResult.playServicesUnavailable());
            return;
        }
        try {
            ActivityTransitionRequest request = new ActivityTransitionRequest(transitions());
            ActivityRecognition.getClient(appContext)
                    .requestActivityTransitionUpdates(
                            request, JourneyDetectionManager.activityPendingIntent(appContext))
                    .addOnSuccessListener(ignored ->
                            callback.onResult(JourneyDetectionRegistrationResult.success()))
                    .addOnFailureListener(e -> {
                        Log.w(TAG, "Activity transition registration failed", e);
                        callback.onResult(mapFailure(e));
                    });
        } catch (RuntimeException e) {
            Log.w(TAG, "Activity transition registration unavailable", e);
            callback.onResult(mapFailure(e));
        }
    }

    @Override
    public void unregisterActivityTransitions() {
        try {
            ActivityRecognition.getClient(appContext)
                    .removeActivityTransitionUpdates(
                            JourneyDetectionManager.activityPendingIntent(appContext))
                    .addOnFailureListener(e ->
                            Log.w(TAG, "Activity transition removal failed", e));
        } catch (RuntimeException e) {
            Log.w(TAG, "Activity transition removal unavailable", e);
        }
    }

    @Override
    public void registerLocationUpdates(@NonNull Callback callback) {
        if (!isPlayServicesAvailable()) {
            callback.onResult(JourneyDetectionRegistrationResult.playServicesUnavailable());
            return;
        }
        try {
            LocationRequest request = new LocationRequest.Builder(
                    Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                    JourneyDetectionManager.LOCATION_INTERVAL_MILLIS)
                    .setMinUpdateIntervalMillis(
                            JourneyDetectionManager.LOCATION_MIN_INTERVAL_MILLIS)
                    .setMinUpdateDistanceMeters(
                            JourneyDetectionManager.LOCATION_MIN_DISTANCE_METERS)
                    .setMaxUpdateDelayMillis(
                            JourneyDetectionManager.LOCATION_MAX_DELAY_MILLIS)
                    .build();
            LocationServices.getFusedLocationProviderClient(appContext)
                    .requestLocationUpdates(
                            request, JourneyDetectionManager.locationPendingIntent(appContext))
                    .addOnSuccessListener(ignored ->
                            callback.onResult(JourneyDetectionRegistrationResult.success()))
                    .addOnFailureListener(e -> {
                        Log.w(TAG, "Detection location updates failed to start", e);
                        callback.onResult(mapFailure(e));
                    });
        } catch (RuntimeException e) {
            Log.w(TAG, "Detection location updates unavailable", e);
            callback.onResult(mapFailure(e));
        }
    }

    @Override
    public void unregisterLocationUpdates() {
        try {
            PendingIntent pendingIntent =
                    JourneyDetectionManager.locationPendingIntent(appContext);
            LocationServices.getFusedLocationProviderClient(appContext)
                    .removeLocationUpdates(pendingIntent)
                    .addOnFailureListener(e ->
                            Log.w(TAG, "Detection location updates failed to stop", e));
        } catch (RuntimeException e) {
            Log.w(TAG, "Detection location update removal unavailable", e);
        }
    }

    private boolean isPlayServicesAvailable() {
        try {
            int status = GoogleApiAvailability.getInstance()
                    .isGooglePlayServicesAvailable(appContext);
            return status == ConnectionResult.SUCCESS;
        } catch (RuntimeException e) {
            Log.w(TAG, "Play Services availability check failed", e);
            return false;
        }
    }

    @NonNull
    private static JourneyDetectionRegistrationResult mapFailure(@NonNull Throwable error) {
        if (error instanceof SecurityException) {
            return JourneyDetectionRegistrationResult.permissionDenied();
        }
        if (error instanceof ApiException) {
            int code = ((ApiException) error).getStatusCode();
            if (code == ConnectionResult.SERVICE_MISSING
                    || code == ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED
                    || code == ConnectionResult.SERVICE_DISABLED
                    || code == ConnectionResult.SERVICE_INVALID) {
                return JourneyDetectionRegistrationResult.playServicesUnavailable();
            }
        }
        return JourneyDetectionRegistrationResult.failure();
    }

    @NonNull
    private static List<ActivityTransition> transitions() {
        List<ActivityTransition> transitions = new ArrayList<>();
        transitions.add(new ActivityTransition.Builder()
                .setActivityType(DetectedActivity.IN_VEHICLE)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                .build());
        transitions.add(new ActivityTransition.Builder()
                .setActivityType(DetectedActivity.IN_VEHICLE)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                .build());
        transitions.add(new ActivityTransition.Builder()
                .setActivityType(DetectedActivity.WALKING)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                .build());
        transitions.add(new ActivityTransition.Builder()
                .setActivityType(DetectedActivity.WALKING)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                .build());
        transitions.add(new ActivityTransition.Builder()
                .setActivityType(DetectedActivity.STILL)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                .build());
        transitions.add(new ActivityTransition.Builder()
                .setActivityType(DetectedActivity.STILL)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                .build());
        return transitions;
    }
}
