package com.titandev.runtime.ui.timeline;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.tracking.TrackingSessionStore;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class TimelineBaselineAnchorTest {

    @Test
    public void liveTripBaselineAnchorStaysAtInitialRequestTime() {
        long requestedAt = 1_000_000L;
        long observedDeparture = 1_600_000L;
        long now = 2_000_000L;

        // Even after observed departure and reopen, baseline anchor must stay at request time.
        assertEquals(requestedAt, TimelineViewModel.resolveBaselineAnchorMillis(
                requestedAt, observedDeparture, now));
    }

    @Test
    public void legacyOrIdlePreviewFallsBackSafely() {
        assertEquals(1_600_000L, TimelineViewModel.resolveBaselineAnchorMillis(
                0L, 1_600_000L, 2_000_000L));
        assertEquals(2_000_000L, TimelineViewModel.resolveBaselineAnchorMillis(
                0L, 0L, 2_000_000L));
    }

    @Test
    public void liveSnapshotCarriesRequestedAtWithoutChangingLegacyConstructors() {
        TrackingSessionStore.LiveSnapshot snapshot = new TrackingSessionStore.LiveSnapshot(
                "route_1", false, false, TripState.WAITING, 0.0, 0, 0L, 0L, 0L, 0L,
                0L, false, HaltReason.NONE, false, 0.0, 0.0, 11L,
                JourneyStatus.WAITING_AT_ORIGIN, false, 10L);
        assertEquals(0L, snapshot.requestedAtMillis);

        snapshot.requestedAtMillis = 1_000_000L;
        assertEquals(1_000_000L, snapshot.requestedAtMillis);
    }
}
