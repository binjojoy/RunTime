package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java registration and runtime-state coordinator for opt-in automatic journey suggestions.
 *
 * <p>It keeps persisted user opt-in separate from the runtime registration state so Settings can
 * distinguish pending, enabled, failed/unavailable and missing-permission states without a Room
 * schema change. All asynchronous callbacks are guarded by a request generation so a late
 * completion can never re-enable detection after the user disabled it.</p>
 */
public final class JourneyDetectionCoordinator {

    public static final long MAX_SESSION_MILLIS = 45L * 60_000L;

    public enum RegistrationState {
        DISABLED,
        PENDING,
        ENABLED,
        FAILED,
        PERMISSIONS_MISSING
    }

    public enum FailureReason {
        NONE,
        REGISTRATION_FAILED,
        PLAY_SERVICES_UNAVAILABLE,
        PERMISSION_DENIED,
        PERMISSIONS_MISSING
    }

    public enum LocationCheckState {
        IDLE,
        PENDING,
        ACTIVE,
        FAILED
    }

    /**
     * Platform operations needed by the coordinator. Implementations are backed by Android
     * preferences, AlarmManager, session storage and the local suggestion repository; tests use
     * an in-memory implementation.
     */
    public interface Host {
        boolean isOptedIn();

        void setOptedIn(boolean optedIn);

        boolean hasDetectionPermissions();

        boolean hasLocationPermissions();

        long currentTimeMillis();

        void scheduleTimeout(long triggerAtMillis, long sessionStartedAtMillis);

        void cancelTimeout();

        @Nullable
        JourneyDetectionSessionStore.Session loadSession();

        @NonNull
        JourneyDetectionSessionStore.Session startSession(long nowMillis);

        void saveSession(@NonNull JourneyDetectionSessionStore.Session session);

        void clearSession();

        void finishAndEvaluateSession(@NonNull JourneyDetectionSessionStore.Session session);
    }

    private final Host host;
    private final JourneyDetectionRegistrationAdapter adapter;
    private final List<Runnable> listeners = new ArrayList<>();

    private RegistrationState state = RegistrationState.DISABLED;
    private FailureReason failureReason = FailureReason.NONE;
    private LocationCheckState locationState = LocationCheckState.IDLE;
    private boolean locationFailure = false;
    private long registrationGeneration = 0L;
    private long locationGeneration = 0L;

    public JourneyDetectionCoordinator(
            @NonNull Host host,
            @NonNull JourneyDetectionRegistrationAdapter adapter) {
        this.host = host;
        this.adapter = adapter;
    }

    public synchronized void addListener(@NonNull Runnable listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public synchronized void removeListener(@NonNull Runnable listener) {
        listeners.remove(listener);
    }

    @NonNull
    public synchronized RegistrationState getState() {
        return state;
    }

    @NonNull
    public synchronized FailureReason getFailureReason() {
        return failureReason;
    }

    @NonNull
    public synchronized LocationCheckState getLocationCheckState() {
        return locationState;
    }

    public synchronized boolean hasLocationFailure() {
        return locationFailure;
    }

    public synchronized boolean isFeatureOptedIn() {
        return host.isOptedIn();
    }

    /**
     * Updates the opt-in preference and starts or stops registration. Returns true only when the
     * feature is actually registered and enabled at the time of return.
     */
    public synchronized boolean setFeatureEnabled(boolean enabled) {
        if (!enabled) {
            disableDetection();
            return false;
        }
        if (!host.hasDetectionPermissions()) {
            host.setOptedIn(false);
            registrationGeneration++;
            cleanupActiveRuntime();
            adapter.unregisterActivityTransitions();
            state = RegistrationState.PERMISSIONS_MISSING;
            failureReason = FailureReason.PERMISSIONS_MISSING;
            locationFailure = false;
            notifyListeners();
            return false;
        }
        host.setOptedIn(true);
        requestActivityRegistration();
        return state == RegistrationState.ENABLED;
    }

    /**
     * Requests activity-transition registration for an already opted-in user. Does nothing if the
     * opt-in preference is off or detection permissions are missing.
     */
    public synchronized void enableDetection() {
        if (!host.isOptedIn() || !host.hasDetectionPermissions()) {
            return;
        }
        if (state == RegistrationState.PENDING || state == RegistrationState.ENABLED) {
            return;
        }
        requestActivityRegistration();
    }

    private void requestActivityRegistration() {
        final long generation = ++registrationGeneration;
        state = RegistrationState.PENDING;
        failureReason = FailureReason.NONE;
        locationFailure = false;
        locationState = LocationCheckState.IDLE;
        notifyListeners();
        adapter.registerActivityTransitions(result -> onActivityRegistrationResult(generation, result));
    }

    private void onActivityRegistrationResult(
            long generation,
            @Nullable JourneyDetectionRegistrationResult result) {
        synchronized (this) {
            if (generation != registrationGeneration) {
                if (!host.isOptedIn()
                        && result != null
                        && result.isSuccess()) {
                    // A late success arrived after disable; remove it instead of enabling.
                    adapter.unregisterActivityTransitions();
                }
                return;
            }
            if (result == null || !result.isSuccess()) {
                registrationGeneration++;
                host.setOptedIn(false);
                adapter.unregisterActivityTransitions();
                cleanupActiveRuntime();
                state = RegistrationState.FAILED;
                failureReason = mapFailureReason(result);
                locationFailure = false;
                notifyListeners();
                return;
            }
            state = RegistrationState.ENABLED;
            failureReason = FailureReason.NONE;
            notifyListeners();
            restoreSessionAfterRegistration();
        }
    }

    @NonNull
    private static FailureReason mapFailureReason(@Nullable JourneyDetectionRegistrationResult result) {
        if (result == null) {
            return FailureReason.REGISTRATION_FAILED;
        }
        if (result.status == JourneyDetectionRegistrationResult.Status.PLAY_SERVICES_UNAVAILABLE) {
            return FailureReason.PLAY_SERVICES_UNAVAILABLE;
        }
        if (result.status == JourneyDetectionRegistrationResult.Status.PERMISSION_DENIED) {
            return FailureReason.PERMISSION_DENIED;
        }
        return FailureReason.REGISTRATION_FAILED;
    }

    public synchronized void disableDetection() {
        host.setOptedIn(false);
        registrationGeneration++;
        locationGeneration++;
        adapter.unregisterActivityTransitions();
        adapter.unregisterLocationUpdates();
        host.cancelTimeout();
        host.clearSession();
        state = RegistrationState.DISABLED;
        failureReason = FailureReason.NONE;
        locationState = LocationCheckState.IDLE;
        locationFailure = false;
        notifyListeners();
    }

    /**
     * Called on app startup and resume. It only registers when the user is still opted in and all
     * required permissions remain granted. Existing failures with the preference already reverted
     * are not retried automatically.
     */
    public synchronized void syncOnStartup() {
        if (!host.isOptedIn()) {
            if (state == RegistrationState.ENABLED || state == RegistrationState.PENDING) {
                registrationGeneration++;
                adapter.unregisterActivityTransitions();
                cleanupActiveRuntime();
                state = RegistrationState.DISABLED;
                failureReason = FailureReason.NONE;
                locationFailure = false;
                notifyListeners();
            }
            return;
        }
        if (!host.hasDetectionPermissions()) {
            registrationGeneration++;
            adapter.unregisterActivityTransitions();
            cleanupActiveRuntime();
            state = RegistrationState.PERMISSIONS_MISSING;
            failureReason = FailureReason.PERMISSIONS_MISSING;
            locationFailure = false;
            notifyListeners();
            return;
        }
        if (state == RegistrationState.ENABLED || state == RegistrationState.PENDING) {
            return;
        }
        requestActivityRegistration();
    }

    private void restoreSessionAfterRegistration() {
        if (!canProcessTransitions()) {
            return;
        }
        JourneyDetectionSessionStore.Session active = host.loadSession();
        if (active == null) {
            return;
        }
        long now = host.currentTimeMillis();
        if (now - active.startedAtMillis >= MAX_SESSION_MILLIS) {
            host.finishAndEvaluateSession(active);
            return;
        }
        host.scheduleTimeout(
                active.startedAtMillis + MAX_SESSION_MILLIS, active.startedAtMillis);
        requestLocationChecks();
    }

    /**
     * Requests transient fused-location updates during an in-vehicle window. Failure is recoverable
     * and clears the active detection window so no misleading session remains.
     */
    public synchronized boolean requestLocationChecks() {
        if (!canProcessTransitions()
                || !host.hasLocationPermissions()
                || state != RegistrationState.ENABLED) {
            return false;
        }
        final long generation = ++locationGeneration;
        locationState = LocationCheckState.PENDING;
        locationFailure = false;
        notifyListeners();
        adapter.registerLocationUpdates(result -> onLocationRegistrationResult(generation, result));
        return true;
    }

    private void onLocationRegistrationResult(
            long generation,
            @Nullable JourneyDetectionRegistrationResult result) {
        synchronized (this) {
            if (generation != locationGeneration) {
                if (!host.isOptedIn()
                        && result != null
                        && result.isSuccess()) {
                    adapter.unregisterLocationUpdates();
                }
                return;
            }
            if (result != null && result.isSuccess()) {
                locationState = LocationCheckState.ACTIVE;
                locationFailure = false;
                notifyListeners();
                return;
            }
            locationGeneration++;
            locationState = LocationCheckState.FAILED;
            locationFailure = true;
            adapter.unregisterLocationUpdates();
            host.cancelTimeout();
            host.clearSession();
            if (!host.hasDetectionPermissions()) {
                registrationGeneration++;
                host.setOptedIn(false);
                adapter.unregisterActivityTransitions();
                state = RegistrationState.FAILED;
                failureReason = FailureReason.PERMISSION_DENIED;
                locationFailure = false;
            }
            notifyListeners();
        }
    }

    public synchronized void stopLocationChecks() {
        locationGeneration++;
        locationState = LocationCheckState.IDLE;
        adapter.unregisterLocationUpdates();
    }

    public synchronized void clearTransientState() {
        locationGeneration++;
        locationState = LocationCheckState.IDLE;
        adapter.unregisterLocationUpdates();
        host.cancelTimeout();
        host.clearSession();
    }

    private void cleanupActiveRuntime() {
        locationGeneration++;
        locationState = LocationCheckState.IDLE;
        adapter.unregisterLocationUpdates();
        host.cancelTimeout();
        host.clearSession();
    }

    /**
     * Receiver guard: transitions are accepted only when the preference is on, all required
     * permissions still exist, and activity-transition registration succeeded.
     */
    public synchronized boolean canProcessTransitions() {
        return host.isOptedIn()
                && host.hasDetectionPermissions()
                && state == RegistrationState.ENABLED;
    }

    public synchronized boolean isLocationWindowActive() {
        return canProcessTransitions()
                && (locationState == LocationCheckState.PENDING
                || locationState == LocationCheckState.ACTIVE);
    }

    public synchronized boolean startTimeoutSession(long nowMillis) {
        return host.startSession(nowMillis) != null;
    }

    @NonNull
    public synchronized JourneyDetectionSessionStore.Session startSession(long nowMillis) {
        return host.startSession(nowMillis);
    }

    public synchronized void saveSession(@NonNull JourneyDetectionSessionStore.Session session) {
        host.saveSession(session);
    }

    public synchronized void scheduleSessionTimeout(
            long triggerAtMillis, long sessionStartedAtMillis) {
        host.scheduleTimeout(triggerAtMillis, sessionStartedAtMillis);
    }

    public synchronized void clearSession() {
        host.clearSession();
    }

    private void notifyListeners() {
        if (listeners.isEmpty()) {
            return;
        }
        List<Runnable> copy = new ArrayList<>(listeners);
        for (Runnable listener : copy) {
            if (listener != null) {
                listener.run();
            }
        }
    }
}
