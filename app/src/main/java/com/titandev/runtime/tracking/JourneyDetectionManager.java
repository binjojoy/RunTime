package com.titandev.runtime.tracking;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.ActivityRecognition;
import com.google.android.gms.location.ActivityTransition;
import com.google.android.gms.location.ActivityTransitionRequest;
import com.google.android.gms.location.DetectedActivity;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Battery-conscious runtime registration for opt-in automatic bus-journey detection.
 *
 * <p>Only activity transitions are registered while the feature is enabled. Location checks are
 * requested briefly after an in-vehicle transition and are removed on vehicle exit, timeout or
 * when the feature is disabled. Only transient bounded detection data is stored locally.</p>
 */
public final class JourneyDetectionManager {

    private static final String TAG = "JourneyDetection";

    public static final long MAX_SESSION_MILLIS = 45L * 60_000L;
    public static final long LOCATION_INTERVAL_MILLIS = 20_000L;
    public static final long LOCATION_MIN_INTERVAL_MILLIS = 15_000L;
    public static final float LOCATION_MIN_DISTANCE_METERS = 25f;
    public static final long LOCATION_MAX_DELAY_MILLIS = 45_000L;

    private static final int REQ_ACTIVITY_TRANSITION = 5101;
    private static final int REQ_DETECTION_LOCATION = 5102;
    private static final int REQ_DETECTION_TIMEOUT = 5103;

    private JourneyDetectionManager() {
    }

    public static boolean hasActivityRecognitionPermission(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return true;
        }
        return ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACTIVITY_RECOGNITION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasForegroundLocationPermission(@NonNull Context context) {
        boolean fine = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        return fine || coarse;
    }

    public static boolean hasBackgroundLocationPermission(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return true;
        }
        return ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasDetectionPermissions(@NonNull Context context) {
        return hasActivityRecognitionPermission(context)
                && hasForegroundLocationPermission(context)
                && hasBackgroundLocationPermission(context);
    }

    /**
     * Updates the opt-in preference and registration. Enabling requires all detection
     * permissions; disabling immediately removes transition and location updates.
     */
    public static boolean setFeatureEnabled(@NonNull Context context, boolean enabled) {
        Context appContext = context.getApplicationContext();
        AppPreferences prefs = new AppPreferences(appContext);
        if (!enabled) {
            prefs.setAutoDetectionEnabled(false);
            disableDetection(appContext);
            return false;
        }
        if (!hasDetectionPermissions(appContext)) {
            prefs.setAutoDetectionEnabled(false);
            disableDetection(appContext);
            return false;
        }
        prefs.setAutoDetectionEnabled(true);
        enableDetection(appContext);
        return true;
    }

    public static void enableDetection(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        AppPreferences prefs = new AppPreferences(appContext);
        if (!prefs.isAutoDetectionEnabled() || !hasDetectionPermissions(appContext)) {
            return;
        }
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
        ActivityTransitionRequest request = new ActivityTransitionRequest(transitions);
        ActivityRecognition.getClient(appContext)
                .requestActivityTransitionUpdates(request, activityPendingIntent(appContext))
                .addOnFailureListener(e ->
                        Log.w(TAG, "Activity transition registration failed", e));
    }

    public static void disableDetection(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        ActivityRecognition.getClient(appContext)
                .removeActivityTransitionUpdates(activityPendingIntent(appContext))
                .addOnFailureListener(e ->
                        Log.w(TAG, "Activity transition removal failed", e));
        stopLocationChecks(appContext);
        cancelTimeout(appContext);
        JourneyDetectionSessionStore.clear(appContext);
    }

    /**
     * Called once when the application starts to keep an explicitly enabled feature registered
     * and to clean up an active session left behind after process death.
     */
    public static void syncOnStartup(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        AppPreferences prefs = new AppPreferences(appContext);
        if (!prefs.isAutoDetectionEnabled()) {
            return;
        }
        if (!hasDetectionPermissions(appContext)) {
            stopLocationChecks(appContext);
            cancelTimeout(appContext);
            JourneyDetectionSessionStore.clear(appContext);
            return;
        }
        enableDetection(appContext);
        JourneyDetectionSessionStore.Session active =
                JourneyDetectionSessionStore.load(appContext);
        if (active == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - active.startedAtMillis >= MAX_SESSION_MILLIS) {
            finishAndEvaluateSession(appContext, active, null);
        } else {
            requestLocationChecks(appContext);
            scheduleTimeout(appContext, active.startedAtMillis + MAX_SESSION_MILLIS);
        }
    }

    public static void requestLocationChecks(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        if (!hasForegroundLocationPermission(appContext)
                || !hasBackgroundLocationPermission(appContext)) {
            return;
        }
        LocationRequest request = new LocationRequest.Builder(
                Priority.PRIORITY_BALANCED_POWER_ACCURACY, LOCATION_INTERVAL_MILLIS)
                .setMinUpdateIntervalMillis(LOCATION_MIN_INTERVAL_MILLIS)
                .setMinUpdateDistanceMeters(LOCATION_MIN_DISTANCE_METERS)
                .setMaxUpdateDelayMillis(LOCATION_MAX_DELAY_MILLIS)
                .build();
        FusedLocationProviderClient client =
                LocationServices.getFusedLocationProviderClient(appContext);
        client.requestLocationUpdates(request, locationPendingIntent(appContext))
                .addOnFailureListener(e ->
                        Log.w(TAG, "Detection location updates failed to start", e));
    }

    public static void stopLocationChecks(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        FusedLocationProviderClient client =
                LocationServices.getFusedLocationProviderClient(appContext);
        client.removeLocationUpdates(locationPendingIntent(appContext))
                .addOnFailureListener(e ->
                        Log.w(TAG, "Detection location updates failed to stop", e));
    }

    public static void scheduleTimeout(@NonNull Context context, long triggerAtMillis) {
        Context appContext = context.getApplicationContext();
        AlarmManager alarmManager =
                (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        long safeTrigger = Math.max(triggerAtMillis, System.currentTimeMillis() + 1000L);
        alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, safeTrigger, timeoutPendingIntent(appContext));
    }

    public static void cancelTimeout(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        AlarmManager alarmManager =
                (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        alarmManager.cancel(timeoutPendingIntent(appContext));
    }

    /**
     * Clears the transient session and stops location checks, then evaluates a suggestion on a
     * disk executor. {@code onDone} is optional and runs on the main thread.
     */
    public static void finishAndEvaluateSession(
            @NonNull Context context,
            @NonNull JourneyDetectionSessionStore.Session session,
            @Nullable Runnable onDone) {
        Context appContext = context.getApplicationContext();
        JourneyDetectionSessionStore.Session active =
                JourneyDetectionSessionStore.load(appContext);
        boolean newerSessionActive = active != null
                && (active.startedAtMillis != session.startedAtMillis
                || active.inVehicleEnterMillis != session.inVehicleEnterMillis);
        if (!newerSessionActive) {
            stopLocationChecks(appContext);
            cancelTimeout(appContext);
            JourneyDetectionSessionStore.clear(appContext);
        }
        AppExecutors executors = executors(appContext);
        executors.diskIO().execute(() -> {
            try {
                JourneyDetectionRepository.evaluateAndStore(appContext, session);
            } catch (RuntimeException e) {
                Log.w(TAG, "Journey suggestion evaluation failed", e);
            }
            if (onDone != null) {
                executors.mainThread().execute(onDone);
            }
        });
    }

    @NonNull
    private static AppExecutors executors(@NonNull Context appContext) {
        if (appContext instanceof RunTimeApplication) {
            return ((RunTimeApplication) appContext).getExecutors();
        }
        return new AppExecutors();
    }

    private static PendingIntent activityPendingIntent(@NonNull Context context) {
        Intent intent = new Intent(context, JourneyDetectionReceiver.class);
        intent.setAction(JourneyDetectionReceiver.ACTION_ACTIVITY_TRANSITION);
        return PendingIntent.getBroadcast(
                context,
                REQ_ACTIVITY_TRANSITION,
                intent,
                pendingIntentFlags(true));
    }

    private static PendingIntent locationPendingIntent(@NonNull Context context) {
        Intent intent = new Intent(context, JourneyDetectionReceiver.class);
        intent.setAction(JourneyDetectionReceiver.ACTION_DETECTION_LOCATION);
        return PendingIntent.getBroadcast(
                context,
                REQ_DETECTION_LOCATION,
                intent,
                pendingIntentFlags(true));
    }

    private static PendingIntent timeoutPendingIntent(@NonNull Context context) {
        Intent intent = new Intent(context, JourneyDetectionReceiver.class);
        intent.setAction(JourneyDetectionReceiver.ACTION_DETECTION_TIMEOUT);
        return PendingIntent.getBroadcast(
                context,
                REQ_DETECTION_TIMEOUT,
                intent,
                pendingIntentFlags(false));
    }

    private static int pendingIntentFlags(boolean mutable) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags |= mutable ? PendingIntent.FLAG_MUTABLE : PendingIntent.FLAG_IMMUTABLE;
        }
        return flags;
    }
}
