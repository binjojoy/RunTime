package com.titandev.runtime.tracking;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Instrumentation coverage for the Android persistence wiring that preserves a pending
 * Stop Trip / alighting choice across process death and recovery verification.
 */
@RunWith(AndroidJUnit4.class)
public class PendingStopRecoveryWiringTest {

    private static final String PREFS_NAME = "runtime_tracking_recovery";
    private static final String KEY_STATES_JSON = "states_json";
    private static final String KEY_STATE_JSON = "state_json";
    private static final long TRIP_ID = 419L;
    private static final long REQUEST_MILLIS = 1_700_000_000_000L;

    private Context context;

    @Before
    public void setUp() {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // Redirect recovery SharedPreferences to an isolated test file so instrumentation
        // never clears or overwrites a developer's real interrupted-trip snapshots.
        context = new ContextWrapper(target) {
            @Override
            public Context getApplicationContext() {
                return this;
            }

            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("test_" + name, mode);
            }
        };
        TrackingRecoveryStore.clearImmediately(context);
    }

    @After
    public void tearDown() {
        TrackingRecoveryStore.clearImmediately(context);
    }

    private static TrackingRecoveryStore.RecoveryState serviceState(long tripId) {
        TrackingRecoveryStore.RecoveryState state = new TrackingRecoveryStore.RecoveryState();
        state.tripId = tripId;
        state.routeId = "route_pending";
        state.serviceClass = "ORD";
        state.operator = "KSRTC";
        state.journeyStatus = "INTERRUPTED";
        state.liveJourneyStatus = "ACTIVE";
        state.requestedAtMillis = 1_600_000_000_000L;
        state.movingSec = 321L;
        state.dwellSec = 45L;
        state.distanceTravelledMeters = 1_875.5;
        state.distanceAlongRouteKm = 1.8755;
        state.progressFraction = 0.4;
        state.updatedAtMillis = 50L;
        return state;
    }

    @Test
    public void servicePendingCandidateWiring_persistsAndReloadsAcrossProcessDeath() {
        TrackingRecoveryStore.RecoveryState state = serviceState(TRIP_ID);
        LiveTrackingService.writePendingStopRequestToRecoveryState(
                state,
                true,
                true,
                2,
                "stop_c",
                "Stop C",
                REQUEST_MILLIS,
                null);
        TrackingRecoveryStore.saveImmediately(context, state);

        // Fresh store read simulates a new process after service death.
        TrackingRecoveryStore.RecoveryState loaded =
                TrackingRecoveryStore.loadForTrip(context, TRIP_ID);
        assertNotNull(loaded);
        assertTrue(loaded.stopConfirmationPending);
        assertTrue(loaded.pendingAlightCandidate);
        assertEquals(2, loaded.pendingAlightStopIndex);
        assertEquals("stop_c", loaded.pendingAlightStopId);
        assertEquals("Stop C", loaded.pendingAlightStopName);
        assertEquals(REQUEST_MILLIS, loaded.pendingStopRequestMillis);
        assertEquals(321L, loaded.movingSec);
        assertEquals(45L, loaded.dwellSec);
        assertEquals(1_875.5, loaded.distanceTravelledMeters, 1e-9);
    }

    @Test
    public void processDeathDuringRecoveryVerification_preservesPendingWithoutChangingCounters() {
        TrackingRecoveryStore.RecoveryState state = serviceState(TRIP_ID);
        PendingStopRecoveryPolicy.PendingRequest heldDuringVerification =
                PendingStopRecoveryPolicy.PendingRequest.alight(
                        2, "stop_c", "Stop C", REQUEST_MILLIS);
        // Service persists while resume verification is still pending (live pending dialog
        // fields are cleared, but the recovered request is held in the snapshot).
        LiveTrackingService.writePendingStopRequestToRecoveryState(
                state,
                false,
                false,
                -1,
                null,
                null,
                0L,
                heldDuringVerification);
        TrackingRecoveryStore.saveImmediately(context, state);

        TrackingRecoveryStore.RecoveryState loaded =
                TrackingRecoveryStore.loadForTrip(context, TRIP_ID);
        assertNotNull(loaded);
        assertTrue(loaded.stopConfirmationPending);
        assertTrue(loaded.pendingAlightCandidate);
        assertEquals(2, loaded.pendingAlightStopIndex);
        assertEquals("stop_c", loaded.pendingAlightStopId);
        assertEquals("Stop C", loaded.pendingAlightStopName);
        assertEquals(REQUEST_MILLIS, loaded.pendingStopRequestMillis);
        assertEquals(321L, loaded.movingSec);
        assertEquals(45L, loaded.dwellSec);
        assertEquals(1_875.5, loaded.distanceTravelledMeters, 1e-9);

        PendingStopRecoveryPolicy.PendingRequest reloaded =
                PendingStopRecoveryPolicy.fromSnapshot(loaded);
        assertNotNull(reloaded);
        assertTrue(reloaded.alightCandidate);
        assertEquals(2, reloaded.alightStopIndex);
        assertEquals(REQUEST_MILLIS, reloaded.requestMillis);
    }

    @Test
    public void keepTrackingWiring_clearsPendingButKeepsTripProgressAndOtherSnapshots() {
        TrackingRecoveryStore.RecoveryState state = serviceState(TRIP_ID);
        LiveTrackingService.writePendingStopRequestToRecoveryState(
                state,
                true,
                true,
                2,
                "stop_c",
                "Stop C",
                REQUEST_MILLIS,
                null);
        TrackingRecoveryStore.saveImmediately(context, state);

        TrackingRecoveryStore.RecoveryState other = serviceState(420L);
        TrackingRecoveryStore.saveImmediately(context, other);

        TrackingRecoveryStore.RecoveryState cleared = serviceState(TRIP_ID);
        LiveTrackingService.writePendingStopRequestToRecoveryState(
                cleared, false, false, -1, null, null, 0L, null);
        TrackingRecoveryStore.saveImmediately(context, cleared);

        TrackingRecoveryStore.RecoveryState loaded =
                TrackingRecoveryStore.loadForTrip(context, TRIP_ID);
        assertNotNull(loaded);
        assertFalse(loaded.stopConfirmationPending);
        assertFalse(loaded.pendingAlightCandidate);
        assertEquals(-1, loaded.pendingAlightStopIndex);
        assertNull(loaded.pendingAlightStopId);
        assertNull(loaded.pendingAlightStopName);
        assertEquals(0L, loaded.pendingStopRequestMillis);
        assertEquals(321L, loaded.movingSec);
        assertEquals(1_875.5, loaded.distanceTravelledMeters, 1e-9);
        assertNull(PendingStopRecoveryPolicy.fromSnapshot(loaded));

        TrackingRecoveryStore.RecoveryState otherLoaded =
                TrackingRecoveryStore.loadForTrip(context, 420L);
        assertNotNull(otherLoaded);
        assertEquals(420L, otherLoaded.tripId);
    }

    @Test
    public void storeClearPendingStopConfirmation_onlyClearsPendingMetadata() {
        TrackingRecoveryStore.RecoveryState state = serviceState(TRIP_ID);
        LiveTrackingService.writePendingStopRequestToRecoveryState(
                state,
                true,
                true,
                2,
                "stop_c",
                "Stop C",
                REQUEST_MILLIS,
                null);
        TrackingRecoveryStore.saveImmediately(context, state);

        TrackingRecoveryStore.clearPendingStopConfirmation(context, TRIP_ID);

        TrackingRecoveryStore.RecoveryState loaded =
                TrackingRecoveryStore.loadForTrip(context, TRIP_ID);
        assertNotNull(loaded);
        assertFalse(loaded.stopConfirmationPending);
        assertFalse(loaded.pendingAlightCandidate);
        assertEquals(-1, loaded.pendingAlightStopIndex);
        assertNull(loaded.pendingAlightStopId);
        assertNull(loaded.pendingAlightStopName);
        assertEquals(0L, loaded.pendingStopRequestMillis);
        assertEquals(321L, loaded.movingSec);
        assertEquals(45L, loaded.dwellSec);
        assertEquals(1_875.5, loaded.distanceTravelledMeters, 1e-9);
        assertEquals("route_pending", loaded.routeId);
    }

    @Test
    public void oldSharedPreferencesJson_withoutPendingFields_hasSafeDefaults() {
        String oldJson = "{\"tripId\":419,\"routeId\":\"route_pending\","
                + "\"journeyStatus\":\"INTERRUPTED\",\"liveJourneyStatus\":\"ACTIVE\","
                + "\"movingSec\":321,\"distanceTravelledMeters\":1875.5,"
                + "\"updatedAtMillis\":50}";
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .remove(KEY_STATE_JSON)
                .putString(KEY_STATES_JSON, "[" + oldJson + "]")
                .commit();

        TrackingRecoveryStore.RecoveryState loaded =
                TrackingRecoveryStore.loadForTrip(context, TRIP_ID);
        assertNotNull(loaded);
        assertFalse(loaded.stopConfirmationPending);
        assertFalse(loaded.pendingAlightCandidate);
        assertEquals(-1, loaded.pendingAlightStopIndex);
        assertNull(loaded.pendingAlightStopId);
        assertNull(loaded.pendingAlightStopName);
        assertEquals(0L, loaded.pendingStopRequestMillis);
        assertEquals(321L, loaded.movingSec);
        assertNull(PendingStopRecoveryPolicy.fromSnapshot(loaded));
    }

    @Test
    public void legacySingleSnapshotKey_preservesPendingFieldsWhenPresent() {
        TrackingRecoveryStore.RecoveryState state = serviceState(TRIP_ID);
        LiveTrackingService.writePendingStopRequestToRecoveryState(
                state, true, false, -1, null, null, REQUEST_MILLIS, null);
        String json = TrackingRecoveryCodec.encode(Collections.singletonList(state));
        // Extract the single state object from the encoded array for the legacy key shape.
        String legacyObject = json.substring(1, json.length() - 1);
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .remove(KEY_STATES_JSON)
                .putString(KEY_STATE_JSON, legacyObject)
                .commit();

        TrackingRecoveryStore.RecoveryState loaded =
                TrackingRecoveryStore.loadForTrip(context, TRIP_ID);
        assertNotNull(loaded);
        assertTrue(loaded.stopConfirmationPending);
        assertFalse(loaded.pendingAlightCandidate);
        assertEquals(-1, loaded.pendingAlightStopIndex);
        assertNull(loaded.pendingAlightStopId);
        assertNull(loaded.pendingAlightStopName);
        assertEquals(REQUEST_MILLIS, loaded.pendingStopRequestMillis);
        PendingStopRecoveryPolicy.PendingRequest pending =
                PendingStopRecoveryPolicy.fromSnapshot(loaded);
        assertNotNull(pending);
        assertFalse(pending.alightCandidate);
        assertNull(pending.alightStopId);
    }

    @Test
    public void genericPendingWiring_neverStoresInventedStopFields() {
        TrackingRecoveryStore.RecoveryState state = serviceState(TRIP_ID);
        LiveTrackingService.writePendingStopRequestToRecoveryState(
                state, true, false, 2, "stop_c", "Stop C", REQUEST_MILLIS, null);
        TrackingRecoveryStore.saveImmediately(context, state);

        TrackingRecoveryStore.RecoveryState loaded =
                TrackingRecoveryStore.loadForTrip(context, TRIP_ID);
        assertNotNull(loaded);
        assertTrue(loaded.stopConfirmationPending);
        assertFalse(loaded.pendingAlightCandidate);
        assertEquals(-1, loaded.pendingAlightStopIndex);
        assertNull(loaded.pendingAlightStopId);
        assertNull(loaded.pendingAlightStopName);
        assertEquals(REQUEST_MILLIS, loaded.pendingStopRequestMillis);
    }
}
