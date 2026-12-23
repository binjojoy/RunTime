package com.titandev.runtime;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.TrackingNotificationModel;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.tracking.TrackingSessionStore;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for the separation between the permanent synthetic-trip marker
 * ({@code simulated}) and the live simulated-feed state ({@code simulationFeedActive}).
 */
public class SimulationFeedStateTest {

    private static TrackingSessionStore.LiveSnapshot snapshot(
            boolean finalized,
            boolean simulated,
            boolean simulationFeedActive) {
        return new TrackingSessionStore.LiveSnapshot(
                "route-1",
                !finalized,
                false,
                TripState.MOVING,
                12.0,
                0,
                0L,
                10L,
                0L,
                0L,
                0L,
                false,
                HaltReason.NONE,
                false,
                40.0,
                1.0,
                42L,
                JourneyStatus.ACTIVE,
                finalized,
                1_700_000_000_000L,
                "",
                0L,
                0.2,
                0.2,
                200.0,
                800.0,
                25.0,
                0.0,
                "s0",
                "s1",
                TrackingQuality.OK,
                false,
                0L,
                0L,
                Collections.<TrackingSessionStore.LiveStopSnapshot>emptyList(),
                true,
                5.0,
                simulated,
                simulationFeedActive);
    }

    private static TrackingSessionStore.LiveSnapshot legacySnapshot(
            boolean finalized,
            boolean simulated) {
        return new TrackingSessionStore.LiveSnapshot(
                "route-1",
                !finalized,
                false,
                TripState.MOVING,
                12.0,
                0,
                0L,
                10L,
                0L,
                0L,
                0L,
                false,
                HaltReason.NONE,
                false,
                40.0,
                1.0,
                42L,
                JourneyStatus.ACTIVE,
                finalized,
                1_700_000_000_000L,
                "",
                0L,
                0.2,
                0.2,
                200.0,
                800.0,
                25.0,
                0.0,
                "s0",
                "s1",
                TrackingQuality.OK,
                false,
                0L,
                0L,
                Collections.<TrackingSessionStore.LiveStopSnapshot>emptyList(),
                true,
                5.0,
                simulated);
    }

    private static TrackingSessionStore.LiveSnapshot minimalLegacySnapshot() {
        return new TrackingSessionStore.LiveSnapshot(
                "route-1",
                true,
                false,
                TripState.MOVING,
                12.0,
                0,
                0L,
                10L,
                0L,
                0L,
                0L,
                false,
                HaltReason.NONE,
                false,
                40.0,
                1.0,
                42L,
                JourneyStatus.ACTIVE,
                false,
                1_700_000_000_000L);
    }

    @Test
    public void activeSimulatedFeedIsSeparateFromPermanentSyntheticMarker() {
        TrackingSessionStore.LiveSnapshot active = snapshot(false, true, true);
        assertTrue(active.simulated);
        assertTrue(active.simulationFeedActive);

        TrackingSessionStore.LiveSnapshot ended = snapshot(true, true, false);
        assertTrue("synthetic marker remains after the feed stops", ended.simulated);
        assertFalse("active feed state must clear when the feed stops",
                ended.simulationFeedActive);
    }

    @Test
    public void activeFeedStateCannotBeTrueForANonSyntheticTrip() {
        TrackingSessionStore.LiveSnapshot inconsistent = snapshot(false, false, true);
        assertFalse(inconsistent.simulated);
        assertFalse("non-synthetic trips never report an active simulated feed",
                inconsistent.simulationFeedActive);
    }

    @Test
    public void legacySnapshotConstructorsPreserveBackwardCompatibleState() {
        TrackingSessionStore.LiveSnapshot activeLegacy = legacySnapshot(false, true);
        assertTrue(activeLegacy.simulated);
        assertTrue(activeLegacy.simulationFeedActive);

        TrackingSessionStore.LiveSnapshot finalizedLegacy = legacySnapshot(true, true);
        assertTrue(finalizedLegacy.simulated);
        assertFalse(finalizedLegacy.simulationFeedActive);

        TrackingSessionStore.LiveSnapshot minimalLegacy = minimalLegacySnapshot();
        assertFalse(minimalLegacy.simulated);
        assertFalse(minimalLegacy.simulationFeedActive);
    }

    @Test
    public void notificationModelUsesActiveFeedStateOnlyForSimulatedTrips() {
        TrackingNotificationModel.Input input = new TrackingNotificationModel.Input();
        input.simulated = true;
        input.simulationFeedActive = true;
        TrackingNotificationModel active = TrackingNotificationModel.from(input);
        assertTrue(active.simulated);
        assertTrue(active.simulationFeedActive);

        input.simulated = true;
        input.simulationFeedActive = false;
        TrackingNotificationModel completed = TrackingNotificationModel.from(input);
        assertTrue(completed.simulated);
        assertFalse(completed.simulationFeedActive);

        input.simulated = false;
        input.simulationFeedActive = true;
        TrackingNotificationModel realTrip = TrackingNotificationModel.from(input);
        assertFalse(realTrip.simulated);
        assertFalse(realTrip.simulationFeedActive);
    }
}
