package com.titandev.runtime.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class JourneyDetectionCoordinatorTest {

    private static final class FakeHost implements JourneyDetectionCoordinator.Host {
        boolean optedIn;
        boolean detectionPermissions = true;
        boolean locationPermissions = true;
        long nowMillis = 1_000_000L;
        JourneyDetectionSessionStore.Session session;
        int evaluatedCount;
        final List<JourneyDetectionSessionStore.Session> evaluated = new ArrayList<>();
        int timeoutScheduledCount;
        long lastTimeoutTrigger;
        long lastTimeoutSessionStarted;
        int timeoutCancelCount;
        int clearSessionCount;

        @Override
        public boolean isOptedIn() {
            return optedIn;
        }

        @Override
        public void setOptedIn(boolean optedIn) {
            this.optedIn = optedIn;
        }

        @Override
        public boolean hasDetectionPermissions() {
            return detectionPermissions;
        }

        @Override
        public boolean hasLocationPermissions() {
            return locationPermissions;
        }

        @Override
        public long currentTimeMillis() {
            return nowMillis;
        }

        @Override
        public void scheduleTimeout(long triggerAtMillis, long sessionStartedAtMillis) {
            timeoutScheduledCount++;
            lastTimeoutTrigger = triggerAtMillis;
            lastTimeoutSessionStarted = sessionStartedAtMillis;
        }

        @Override
        public void cancelTimeout() {
            timeoutCancelCount++;
        }

        @Nullable
        @Override
        public JourneyDetectionSessionStore.Session loadSession() {
            return session;
        }

        @NonNull
        @Override
        public JourneyDetectionSessionStore.Session startSession(long nowMillis) {
            JourneyDetectionSessionStore.Session started =
                    new JourneyDetectionSessionStore.Session();
            started.startedAtMillis = nowMillis;
            started.inVehicleEnterMillis = nowMillis;
            session = started;
            return started;
        }

        @Override
        public void saveSession(@NonNull JourneyDetectionSessionStore.Session session) {
            this.session = session;
        }

        @Override
        public void clearSession() {
            clearSessionCount++;
            session = null;
        }

        @Override
        public void finishAndEvaluateSession(
                @NonNull JourneyDetectionSessionStore.Session session) {
            evaluatedCount++;
            evaluated.add(session);
            if (this.session == session) {
                this.session = null;
            }
        }
    }

    private static final class FakeAdapter
            implements JourneyDetectionRegistrationAdapter {
        int activityRegisterCalls;
        int activityUnregisterCalls;
        int locationRegisterCalls;
        int locationUnregisterCalls;
        final List<Callback> pendingActivityCallbacks = new ArrayList<>();
        final List<Callback> pendingLocationCallbacks = new ArrayList<>();
        JourneyDetectionRegistrationResult activityResult =
                JourneyDetectionRegistrationResult.success();
        JourneyDetectionRegistrationResult locationResult =
                JourneyDetectionRegistrationResult.success();
        boolean autoCompleteActivity;
        boolean autoCompleteLocation;

        @Override
        public void registerActivityTransitions(@NonNull Callback callback) {
            activityRegisterCalls++;
            if (autoCompleteActivity) {
                callback.onResult(activityResult);
            } else {
                pendingActivityCallbacks.add(callback);
            }
        }

        @Override
        public void unregisterActivityTransitions() {
            activityUnregisterCalls++;
        }

        @Override
        public void registerLocationUpdates(@NonNull Callback callback) {
            locationRegisterCalls++;
            if (autoCompleteLocation) {
                callback.onResult(locationResult);
            } else {
                pendingLocationCallbacks.add(callback);
            }
        }

        @Override
        public void unregisterLocationUpdates() {
            locationUnregisterCalls++;
        }

        void completeActivity(@NonNull JourneyDetectionRegistrationResult result) {
            assertFalse("No pending activity registration", pendingActivityCallbacks.isEmpty());
            Callback callback = pendingActivityCallbacks.remove(0);
            callback.onResult(result);
        }

        void completeLocation(@NonNull JourneyDetectionRegistrationResult result) {
            assertFalse("No pending location registration", pendingLocationCallbacks.isEmpty());
            Callback callback = pendingLocationCallbacks.remove(0);
            callback.onResult(result);
        }
    }

    @Test
    public void registrationSuccess_reportsPendingThenEnabled() {
        FakeHost host = new FakeHost();
        FakeAdapter adapter = new FakeAdapter();
        JourneyDetectionCoordinator coordinator =
                new JourneyDetectionCoordinator(host, adapter);
        final int[] notifications = {0};
        coordinator.addListener(() -> notifications[0]++);

        assertEquals(JourneyDetectionCoordinator.RegistrationState.DISABLED,
                coordinator.getState());
        assertFalse(coordinator.setFeatureEnabled(true));
        assertEquals(JourneyDetectionCoordinator.RegistrationState.PENDING,
                coordinator.getState());
        assertTrue(host.isOptedIn());
        assertEquals(1, adapter.activityRegisterCalls);
        assertEquals(0, adapter.locationRegisterCalls);
        assertTrue(notifications[0] >= 1);

        adapter.completeActivity(JourneyDetectionRegistrationResult.success());
        assertEquals(JourneyDetectionCoordinator.RegistrationState.ENABLED,
                coordinator.getState());
        assertEquals(JourneyDetectionCoordinator.FailureReason.NONE,
                coordinator.getFailureReason());
        assertTrue(coordinator.canProcessTransitions());
        assertEquals(0, adapter.locationRegisterCalls);
    }

    @Test
    public void activityTransitionRegistrationFailure_revertsOptInAndDoesNotStartLocation() {
        FakeHost host = new FakeHost();
        FakeAdapter adapter = new FakeAdapter();
        JourneyDetectionCoordinator coordinator =
                new JourneyDetectionCoordinator(host, adapter);

        coordinator.setFeatureEnabled(true);
        adapter.completeActivity(JourneyDetectionRegistrationResult.failure());

        assertEquals(JourneyDetectionCoordinator.RegistrationState.FAILED,
                coordinator.getState());
        assertEquals(JourneyDetectionCoordinator.FailureReason.REGISTRATION_FAILED,
                coordinator.getFailureReason());
        assertFalse("Failed registration must not leave a false enabled preference",
                host.isOptedIn());
        assertFalse(coordinator.canProcessTransitions());
        assertEquals(0, adapter.locationRegisterCalls);
        assertNull(host.session);
        assertEquals(0, host.evaluatedCount);
    }

    @Test
    public void playServicesUnavailable_isReportedDistinctlyAndDoesNotEnable() {
        FakeHost host = new FakeHost();
        FakeAdapter adapter = new FakeAdapter();
        JourneyDetectionCoordinator coordinator =
                new JourneyDetectionCoordinator(host, adapter);

        coordinator.setFeatureEnabled(true);
        adapter.completeActivity(JourneyDetectionRegistrationResult.playServicesUnavailable());

        assertEquals(JourneyDetectionCoordinator.RegistrationState.FAILED,
                coordinator.getState());
        assertEquals(JourneyDetectionCoordinator.FailureReason.PLAY_SERVICES_UNAVAILABLE,
                coordinator.getFailureReason());
        assertFalse(host.isOptedIn());
        assertFalse(coordinator.canProcessTransitions());
        assertEquals(0, adapter.locationRegisterCalls);
        assertEquals(0, host.evaluatedCount);
    }

    @Test
    public void fusedLocationRegistrationFailure_clearsWindowAndDoesNotCreateSuggestion() {
        FakeHost host = new FakeHost();
        FakeAdapter adapter = new FakeAdapter();
        JourneyDetectionCoordinator coordinator =
                new JourneyDetectionCoordinator(host, adapter);
        enableSuccessfully(coordinator, adapter);

        JourneyDetectionSessionStore.Session session = coordinator.startSession(host.nowMillis);
        assertNotNull(session);
        coordinator.scheduleSessionTimeout(
                host.nowMillis + JourneyDetectionCoordinator.MAX_SESSION_MILLIS,
                session.startedAtMillis);
        assertTrue(coordinator.requestLocationChecks());
        assertEquals(JourneyDetectionCoordinator.LocationCheckState.PENDING,
                coordinator.getLocationCheckState());

        adapter.completeLocation(JourneyDetectionRegistrationResult.failure());

        assertEquals(JourneyDetectionCoordinator.LocationCheckState.FAILED,
                coordinator.getLocationCheckState());
        assertTrue(coordinator.hasLocationFailure());
        assertEquals("Activity registration remains enabled for a later recovery attempt",
                JourneyDetectionCoordinator.RegistrationState.ENABLED,
                coordinator.getState());
        assertNull("Location failure must clear the misleading active session", host.session);
        assertEquals(0, host.evaluatedCount);
        assertTrue(host.timeoutCancelCount >= 1);
        assertTrue(adapter.locationUnregisterCalls >= 1);

        // Next in-vehicle window can retry location registration.
        coordinator.startSession(host.nowMillis + 10_000L);
        assertTrue(coordinator.requestLocationChecks());
        assertFalse(coordinator.hasLocationFailure());
        adapter.completeLocation(JourneyDetectionRegistrationResult.success());
        assertEquals(JourneyDetectionCoordinator.LocationCheckState.ACTIVE,
                coordinator.getLocationCheckState());
    }

    @Test
    public void permissionsRevokedWhileEnabled_stopsRuntimeAndBlocksReceiverProcessing() {
        FakeHost host = new FakeHost();
        FakeAdapter adapter = new FakeAdapter();
        JourneyDetectionCoordinator coordinator =
                new JourneyDetectionCoordinator(host, adapter);
        enableSuccessfully(coordinator, adapter);
        coordinator.startSession(host.nowMillis);
        assertTrue(coordinator.canProcessTransitions());

        host.detectionPermissions = false;
        coordinator.syncOnStartup();

        assertEquals(JourneyDetectionCoordinator.RegistrationState.PERMISSIONS_MISSING,
                coordinator.getState());
        assertFalse(coordinator.canProcessTransitions());
        assertNull(host.session);
        assertTrue(host.timeoutCancelCount >= 1);
        assertTrue(adapter.activityUnregisterCalls >= 1);
        assertEquals(0, host.evaluatedCount);

        host.detectionPermissions = true;
        coordinator.syncOnStartup();
        assertEquals(JourneyDetectionCoordinator.RegistrationState.PENDING,
                coordinator.getState());
        adapter.completeActivity(JourneyDetectionRegistrationResult.success());
        assertEquals(JourneyDetectionCoordinator.RegistrationState.ENABLED,
                coordinator.getState());
    }

    @Test
    public void disableWhileRegistrationInFlight_ignoresLateActivityAndLocationSuccess() {
        FakeHost host = new FakeHost();
        FakeAdapter adapter = new FakeAdapter();
        JourneyDetectionCoordinator coordinator =
                new JourneyDetectionCoordinator(host, adapter);

        coordinator.setFeatureEnabled(true);
        assertEquals(JourneyDetectionCoordinator.RegistrationState.PENDING,
                coordinator.getState());
        JourneyDetectionRegistrationAdapter.Callback staleActivity =
                adapter.pendingActivityCallbacks.remove(0);
        coordinator.disableDetection();
        assertEquals(JourneyDetectionCoordinator.RegistrationState.DISABLED,
                coordinator.getState());
        assertFalse(host.isOptedIn());
        assertNull(host.session);
        int unregistersAfterDisable = adapter.activityUnregisterCalls;

        staleActivity.onResult(JourneyDetectionRegistrationResult.success());
        assertEquals("Late success must not re-enable after disable",
                JourneyDetectionCoordinator.RegistrationState.DISABLED,
                coordinator.getState());
        assertFalse(coordinator.canProcessTransitions());
        assertFalse(host.isOptedIn());
        assertEquals(unregistersAfterDisable + 1, adapter.activityUnregisterCalls);
        assertEquals(0, adapter.locationRegisterCalls);

        // Location registration in flight is also ignored after disable.
        enableSuccessfully(coordinator, adapter);
        coordinator.startSession(host.nowMillis);
        coordinator.requestLocationChecks();
        JourneyDetectionRegistrationAdapter.Callback staleLocation =
                adapter.pendingLocationCallbacks.remove(0);
        coordinator.disableDetection();
        staleLocation.onResult(JourneyDetectionRegistrationResult.success());
        assertEquals(JourneyDetectionCoordinator.LocationCheckState.IDLE,
                coordinator.getLocationCheckState());
        assertEquals(JourneyDetectionCoordinator.RegistrationState.DISABLED,
                coordinator.getState());
        assertNull(host.session);
    }

    @Test
    public void permissionsRevokedWhileDisabled_stopsReceiverProcessingAndCleanup() {
        FakeHost host = new FakeHost();
        FakeAdapter adapter = new FakeAdapter();
        JourneyDetectionCoordinator coordinator =
                new JourneyDetectionCoordinator(host, adapter);

        host.optedIn = true;
        host.detectionPermissions = false;
        coordinator.syncOnStartup();

        assertEquals(JourneyDetectionCoordinator.RegistrationState.PERMISSIONS_MISSING,
                coordinator.getState());
        assertEquals(0, adapter.activityRegisterCalls);
        assertFalse(coordinator.canProcessTransitions());
        assertNull(host.session);
    }

    @Test
    public void processDeathAndStartupReRegistration_onlyWhenOptedInAndPermitted() {
        FakeHost host = new FakeHost();
        host.optedIn = true;
        host.session = new JourneyDetectionSessionStore.Session();
        host.session.startedAtMillis = host.nowMillis - 5_000L;
        host.session.inVehicleEnterMillis = host.nowMillis - 5_000L;

        FakeAdapter afterProcessDeath = new FakeAdapter();
        JourneyDetectionCoordinator restarted =
                new JourneyDetectionCoordinator(host, afterProcessDeath);
        assertEquals(JourneyDetectionCoordinator.RegistrationState.DISABLED,
                restarted.getState());

        restarted.syncOnStartup();
        assertEquals(JourneyDetectionCoordinator.RegistrationState.PENDING,
                restarted.getState());
        assertEquals(1, afterProcessDeath.activityRegisterCalls);
        assertEquals("Location checks wait for transition registration success",
                0, afterProcessDeath.locationRegisterCalls);
        assertNotNull(host.session);

        afterProcessDeath.completeActivity(JourneyDetectionRegistrationResult.success());
        assertEquals(JourneyDetectionCoordinator.RegistrationState.ENABLED,
                restarted.getState());
        assertEquals(1, afterProcessDeath.locationRegisterCalls);
        assertTrue(host.timeoutScheduledCount >= 1);
        afterProcessDeath.completeLocation(JourneyDetectionRegistrationResult.success());
        assertEquals(JourneyDetectionCoordinator.LocationCheckState.ACTIVE,
                restarted.getLocationCheckState());

        // Revoked permissions at startup prevent re-registration and clear stale session.
        FakeHost revokedHost = new FakeHost();
        revokedHost.optedIn = true;
        revokedHost.detectionPermissions = false;
        revokedHost.session = new JourneyDetectionSessionStore.Session();
        revokedHost.session.startedAtMillis = revokedHost.nowMillis;
        FakeAdapter revokedAdapter = new FakeAdapter();
        JourneyDetectionCoordinator revoked =
                new JourneyDetectionCoordinator(revokedHost, revokedAdapter);
        revoked.syncOnStartup();
        assertEquals(JourneyDetectionCoordinator.RegistrationState.PERMISSIONS_MISSING,
                revoked.getState());
        assertEquals(0, revokedAdapter.activityRegisterCalls);
        assertNull(revokedHost.session);
    }

    @Test
    public void failure_doesNotStartLocationUpdatesOrCreatePendingSuggestion() {
        FakeHost host = new FakeHost();
        host.optedIn = true;
        host.session = new JourneyDetectionSessionStore.Session();
        host.session.startedAtMillis = host.nowMillis - 10_000L;
        host.session.inVehicleEnterMillis = host.nowMillis - 10_000L;
        FakeAdapter adapter = new FakeAdapter();

        JourneyDetectionCoordinator coordinator =
                new JourneyDetectionCoordinator(host, adapter);
        coordinator.syncOnStartup();
        adapter.completeActivity(JourneyDetectionRegistrationResult.playServicesUnavailable());

        assertEquals(JourneyDetectionCoordinator.RegistrationState.FAILED,
                coordinator.getState());
        assertEquals(0, adapter.locationRegisterCalls);
        assertNull(host.session);
        assertEquals(0, host.evaluatedCount);
    }

    @Test
    public void duplicateTransitionAndStaleTimeoutOrExitAreIgnored() {
        JourneyDetectionSessionStore.Session session =
                new JourneyDetectionSessionStore.Session();
        session.startedAtMillis = 2_000L;
        session.inVehicleEnterMillis = 2_000L;

        assertTrue(JourneyDetectionEventPolicy.shouldStartInVehicleSession(null));
        assertFalse("Duplicate enter transition must not start another session",
                JourneyDetectionEventPolicy.shouldStartInVehicleSession(session));
        assertTrue("Stale exit before session enter must be ignored",
                JourneyDetectionEventPolicy.shouldIgnoreInVehicleExit(session, 1_999L));
        assertFalse(JourneyDetectionEventPolicy.shouldIgnoreInVehicleExit(session, 2_000L));
        assertTrue(JourneyDetectionEventPolicy.shouldIgnoreActivityEventForSession(
                session, 1_500L));
        assertFalse(JourneyDetectionEventPolicy.shouldIgnoreActivityEventForSession(
                session, 2_100L));
        assertFalse("Timeout for an older session must be stale",
                JourneyDetectionEventPolicy.isTimeoutForSession(session, 1_000L));
        assertTrue(JourneyDetectionEventPolicy.isTimeoutForSession(session, 2_000L));
        assertFalse(JourneyDetectionEventPolicy.isTimeoutForSession(null, 2_000L));
    }

    private static void enableSuccessfully(
            JourneyDetectionCoordinator coordinator,
            FakeAdapter adapter) {
        coordinator.setFeatureEnabled(true);
        adapter.completeActivity(JourneyDetectionRegistrationResult.success());
        assertEquals(JourneyDetectionCoordinator.RegistrationState.ENABLED,
                coordinator.getState());
    }
}
