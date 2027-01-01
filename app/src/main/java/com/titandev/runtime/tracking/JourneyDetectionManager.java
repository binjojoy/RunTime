package com.titandev.runtime.tracking;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;

import java.util.HashMap;
import java.util.Map;

/**
 * Battery-conscious runtime registration for opt-in automatic bus-journey detection.
 *
 * <p>Only activity transitions are registered while the feature is enabled. Location checks are
 * requested briefly after an in-vehicle transition and are removed on vehicle exit, timeout or
 * when the feature is disabled. Registration success/failure is tracked at runtime through an
 * injectable adapter so the UI never reports the feature as enabled when registration failed.</p>
 */
public final class JourneyDetectionManager {

    private static final String TAG = "JourneyDetection";

    public static final long MAX_SESSION_MILLIS =
            JourneyDetectionCoordinator.MAX_SESSION_MILLIS;
    public static final long LOCATION_INTERVAL_MILLIS = 20_000L;
    public static final long LOCATION_MIN_INTERVAL_MILLIS = 15_000L;
    public static final float LOCATION_MIN_DISTANCE_METERS = 25f;
    public static final long LOCATION_MAX_DELAY_MILLIS = 45_000L;

    private static final int REQ_ACTIVITY_TRANSITION = 5101;
    private static final int REQ_DETECTION_LOCATION = 5102;
    private static final int REQ_DETECTION_TIMEOUT = 5103;

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Map<Runnable, Runnable> LISTENER_FORWARDERS = new HashMap<>();

    private static volatile JourneyDetectionCoordinator coordinator;
    @Nullable
    private static volatile JourneyDetectionRegistrationAdapter adapterOverride;

    private JourneyDetectionManager() {
    }

    /**
     * Test seam allowing a fake Play Services registration adapter to be injected without live
     * Google Play Services. Passing {@code null} restores the real adapter.
     */
    public static synchronized void setRegistrationAdapterForTesting(
            @Nullable JourneyDetectionRegistrationAdapter adapter) {
        adapterOverride = adapter;
        coordinator = null;
        synchronized (LISTENER_FORWARDERS) {
            LISTENER_FORWARDERS.clear();
        }
    }

    public static void addRegistrationStateListener(
            @NonNull Context context, @NonNull Runnable listener) {
        JourneyDetectionCoordinator target = coordinator(context);
        Runnable forwarder;
        synchronized (LISTENER_FORWARDERS) {
            forwarder = LISTENER_FORWARDERS.get(listener);
            if (forwarder == null) {
                final Runnable actual = listener;
                forwarder = () -> MAIN_HANDLER.post(actual);
                LISTENER_FORWARDERS.put(listener, forwarder);
            }
        }
        target.addListener(forwarder);
    }

    public static void removeRegistrationStateListener(
            @NonNull Context context, @NonNull Runnable listener) {
        JourneyDetectionCoordinator target = coordinator(context);
        Runnable forwarder;
        synchronized (LISTENER_FORWARDERS) {
            forwarder = LISTENER_FORWARDERS.remove(listener);
        }
        if (forwarder != null) {
            target.removeListener(forwarder);
        }
    }

    @NonNull
    public static JourneyDetectionCoordinator.RegistrationState getRegistrationState(
            @NonNull Context context) {
        return coordinator(context).getState();
    }

    @NonNull
    public static JourneyDetectionCoordinator.FailureReason getRegistrationFailureReason(
            @NonNull Context context) {
        return coordinator(context).getFailureReason();
    }

    @NonNull
    public static JourneyDetectionCoordinator.LocationCheckState getLocationCheckState(
            @NonNull Context context) {
        return coordinator(context).getLocationCheckState();
    }

    public static boolean hasLocationRegistrationFailure(@NonNull Context context) {
        return coordinator(context).hasLocationFailure();
    }

    @NonNull
    private static synchronized JourneyDetectionCoordinator coordinator(
            @NonNull Context context) {
        Context appContext = context.getApplicationContext();
        JourneyDetectionCoordinator current = coordinator;
        if (current == null) {
            JourneyDetectionRegistrationAdapter adapter = adapterOverride != null
                    ? adapterOverride
                    : new PlayServicesJourneyDetectionAdapter(appContext);
            current = new JourneyDetectionCoordinator(new AndroidHost(appContext), adapter);
            coordinator = current;
        }
        return current;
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
     * permissions; disabling immediately removes transition and location updates. Returns true
     * only when activity-transition registration has already succeeded.
     */
    public static boolean setFeatureEnabled(@NonNull Context context, boolean enabled) {
        Context appContext = context.getApplicationContext();
        return coordinator(appContext).setFeatureEnabled(enabled);
    }

    public static void enableDetection(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        coordinator(appContext).enableDetection();
    }

    public static void disableDetection(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        coordinator(appContext).disableDetection();
    }

    /**
     * Called on application startup/resume to keep an explicitly opted-in feature registered when
     * permissions remain granted, or to clean up a revoked/invalid runtime state.
     */
    public static void syncOnStartup(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        coordinator(appContext).syncOnStartup();
    }

    public static boolean requestLocationChecks(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        return coordinator(appContext).requestLocationChecks();
    }

    public static void stopLocationChecks(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        coordinator(appContext).stopLocationChecks();
    }

    public static void clearTransientState(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        coordinator(appContext).clearTransientState();
    }

    public static void scheduleTimeout(@NonNull Context context, long triggerAtMillis) {
        scheduleTimeout(context, triggerAtMillis, 0L);
    }

    public static void scheduleTimeout(
            @NonNull Context context, long triggerAtMillis, long sessionStartedAtMillis) {
        Context appContext = context.getApplicationContext();
        AlarmManager alarmManager =
                (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        long safeTrigger = Math.max(triggerAtMillis, System.currentTimeMillis() + 1000L);
        alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                safeTrigger,
                timeoutPendingIntent(appContext, sessionStartedAtMillis));
    }

    public static void cancelTimeout(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        AlarmManager alarmManager =
                (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        alarmManager.cancel(timeoutPendingIntent(appContext, 0L));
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

    /**
     * Receiver/guard check used to ignore transition intents unless preference, registration and
     * permissions are all valid.
     */
    public static boolean isTransitionRegistrationValid(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        return coordinator(appContext).canProcessTransitions();
    }

    public static boolean isLocationWindowActive(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        return coordinator(appContext).isLocationWindowActive();
    }

    @NonNull
    static JourneyDetectionSessionStore.Session startSession(
            @NonNull Context context, long nowMillis) {
        return coordinator(context.getApplicationContext()).startSession(nowMillis);
    }

    static void saveSession(
            @NonNull Context context, @NonNull JourneyDetectionSessionStore.Session session) {
        coordinator(context.getApplicationContext()).saveSession(session);
    }

    static void scheduleSessionTimeout(
            @NonNull Context context, long triggerAtMillis, long sessionStartedAtMillis) {
        coordinator(context.getApplicationContext()).scheduleSessionTimeout(
                triggerAtMillis, sessionStartedAtMillis);
    }

    @NonNull
    private static AppExecutors executors(@NonNull Context appContext) {
        if (appContext instanceof RunTimeApplication) {
            return ((RunTimeApplication) appContext).getExecutors();
        }
        return new AppExecutors();
    }

    @NonNull
    static PendingIntent activityPendingIntent(@NonNull Context context) {
        Intent intent = new Intent(context, JourneyDetectionReceiver.class);
        intent.setAction(JourneyDetectionReceiver.ACTION_ACTIVITY_TRANSITION);
        return PendingIntent.getBroadcast(
                context,
                REQ_ACTIVITY_TRANSITION,
                intent,
                pendingIntentFlags(true));
    }

    @NonNull
    static PendingIntent locationPendingIntent(@NonNull Context context) {
        Intent intent = new Intent(context, JourneyDetectionReceiver.class);
        intent.setAction(JourneyDetectionReceiver.ACTION_DETECTION_LOCATION);
        return PendingIntent.getBroadcast(
                context,
                REQ_DETECTION_LOCATION,
                intent,
                pendingIntentFlags(true));
    }

    @NonNull
    private static PendingIntent timeoutPendingIntent(
            @NonNull Context context, long sessionStartedAtMillis) {
        Intent intent = new Intent(context, JourneyDetectionReceiver.class);
        intent.setAction(JourneyDetectionReceiver.ACTION_DETECTION_TIMEOUT);
        if (sessionStartedAtMillis > 0L) {
            intent.putExtra(
                    JourneyDetectionReceiver.EXTRA_SESSION_STARTED_AT,
                    sessionStartedAtMillis);
        }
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

    private static final class AndroidHost implements JourneyDetectionCoordinator.Host {
        private final Context appContext;

        AndroidHost(@NonNull Context appContext) {
            this.appContext = appContext;
        }

        @Override
        public boolean isOptedIn() {
            return new AppPreferences(appContext).isAutoDetectionEnabled();
        }

        @Override
        public void setOptedIn(boolean optedIn) {
            new AppPreferences(appContext).setAutoDetectionEnabled(optedIn);
        }

        @Override
        public boolean hasDetectionPermissions() {
            return JourneyDetectionManager.hasDetectionPermissions(appContext);
        }

        @Override
        public boolean hasLocationPermissions() {
            return JourneyDetectionManager.hasForegroundLocationPermission(appContext)
                    && JourneyDetectionManager.hasBackgroundLocationPermission(appContext);
        }

        @Override
        public long currentTimeMillis() {
            return System.currentTimeMillis();
        }

        @Override
        public void scheduleTimeout(long triggerAtMillis, long sessionStartedAtMillis) {
            JourneyDetectionManager.scheduleTimeout(
                    appContext, triggerAtMillis, sessionStartedAtMillis);
        }

        @Override
        public void cancelTimeout() {
            JourneyDetectionManager.cancelTimeout(appContext);
        }

        @Nullable
        @Override
        public JourneyDetectionSessionStore.Session loadSession() {
            return JourneyDetectionSessionStore.load(appContext);
        }

        @NonNull
        @Override
        public JourneyDetectionSessionStore.Session startSession(long nowMillis) {
            return JourneyDetectionSessionStore.startSession(appContext, nowMillis);
        }

        @Override
        public void saveSession(@NonNull JourneyDetectionSessionStore.Session session) {
            JourneyDetectionSessionStore.save(appContext, session);
        }

        @Override
        public void clearSession() {
            JourneyDetectionSessionStore.clear(appContext);
        }

        @Override
        public void finishAndEvaluateSession(
                @NonNull JourneyDetectionSessionStore.Session session) {
            JourneyDetectionManager.finishAndEvaluateSession(appContext, session, null);
        }
    }
}
