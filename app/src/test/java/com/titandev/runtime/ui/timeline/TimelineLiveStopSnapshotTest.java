package com.titandev.runtime.ui.timeline;

import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopProgressStatus;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.tracking.TrackingSessionStore;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TimelineLiveStopSnapshotTest {

    @Test
    public void liveStopSnapshotValuesOverrideOnlyTheLiveColumn() {
        StopEntity stop = stop("stop_1");
        RouteStopEntity routeStop = routeStop("stop_1", 1);
        EtaPredictionEngine.StopEtaPrediction preview = new EtaPredictionEngine.StopEtaPrediction(
                "stop_1",
                1_000_000L,
                1_020_000L,
                980_000L,
                1_100_000L,
                1_200_000L,
                1_120_000L,
                2L,
                true,
                4);
        TrackingSessionStore.LiveStopSnapshot live =
                new TrackingSessionStore.LiveStopSnapshot(
                        1,
                        "stop_1",
                        StopProgressStatus.CURRENT,
                        1_000_000L,
                        1_020_000L,
                        1_050_000L,
                        1_065_000L,
                        false,
                        false,
                        false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED,
                        0.72);

        TimelineViewModel.TimelineStopItem item = new TimelineViewModel.TimelineStopItem(
                stop, routeStop, preview, TimelineViewModel.NodeStatus.CURRENT,
                HaltReason.NONE, live);

        assertEquals(1_050_000L, item.displayReachMillis());
        assertEquals(1_065_000L, item.displayLeaveMillis());
        assertEquals(1_000_000L, item.prediction.baselineReachMillis);
        assertEquals(1_020_000L, item.prediction.baselineLeaveMillis);
        assertEquals(EtaEstimateSource.LIVE_GPS_ADJUSTED, item.liveStop.source);
        assertEquals(0.72, item.liveStop.confidence, 1e-9);

        TimelineViewModel.TimelineStopItem idle = new TimelineViewModel.TimelineStopItem(
                stop, routeStop, preview, TimelineViewModel.NodeStatus.UPCOMING,
                HaltReason.NONE);
        assertNull(idle.liveStop);
        assertEquals(1_100_000L, idle.displayReachMillis());
        assertEquals(1_120_000L, idle.displayLeaveMillis());
    }

    @Test
    public void legacyItemWithNullPredictionIsSafeAndShowsUnavailable() {
        TimelineViewModel.TimelineStopItem item = new TimelineViewModel.TimelineStopItem(
                stop("stop_0"),
                routeStop("stop_0", 0),
                null,
                TimelineViewModel.NodeStatus.UPCOMING,
                HaltReason.NONE);
        assertEquals(0L, item.displayReachMillis());
        assertEquals(0L, item.displayLeaveMillis());
        assertNull(item.liveStop);
    }

    @Test
    public void findLiveStopSnapshotMatchesStopIdentityAndIgnoresStaleIndex() {
        TrackingSessionStore.LiveStopSnapshot stopA = snapshot(0, "stop_a", 10_000L);
        TrackingSessionStore.LiveStopSnapshot stopB = snapshot(1, "stop_b", 20_000L);
        List<TrackingSessionStore.LiveStopSnapshot> snapshots = Arrays.asList(stopB, stopA);

        TrackingSessionStore.LiveStopSnapshot foundA =
                TimelineViewModel.findLiveStopSnapshot(snapshots, 0, "stop_a");
        assertNotNull(foundA);
        assertEquals("stop_a", foundA.stopId);
        assertEquals(10_000L, foundA.liveReachMillis);

        TrackingSessionStore.LiveStopSnapshot foundB =
                TimelineViewModel.findLiveStopSnapshot(snapshots, 1, "stop_b");
        assertNotNull(foundB);
        assertEquals("stop_b", foundB.stopId);

        assertNull(TimelineViewModel.findLiveStopSnapshot(
                snapshots, 0, "missing_stop"));
        assertNull(TimelineViewModel.findLiveStopSnapshot(
                Collections.<TrackingSessionStore.LiveStopSnapshot>emptyList(),
                0, "stop_a"));
    }

    @Test
    public void liveStopSnapshotLegacyConstructorDefaultsSourceAndClampsConfidence() {
        TrackingSessionStore.LiveStopSnapshot legacy =
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop_a", StopProgressStatus.UPCOMING,
                        1000L, 2000L, 1500L, 2500L, false, false, false);
        assertEquals(EtaEstimateSource.UNAVAILABLE, legacy.source);
        assertEquals(0.0, legacy.confidence, 1e-9);
        assertFalse(legacy.hasObservedReach);

        TrackingSessionStore.LiveStopSnapshot clamped =
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop_a", StopProgressStatus.UPCOMING,
                        1000L, 2000L, 1500L, 2500L, false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 1.5);
        assertEquals(1.0, clamped.confidence, 1e-9);
    }

    private static TrackingSessionStore.LiveStopSnapshot snapshot(
            int index, String stopId, long liveReach) {
        return new TrackingSessionStore.LiveStopSnapshot(
                index,
                stopId,
                StopProgressStatus.UPCOMING,
                liveReach - 1000L,
                liveReach,
                liveReach,
                liveReach + 1000L,
                false,
                false,
                false,
                EtaEstimateSource.LIVE_GPS_ADJUSTED,
                0.5);
    }

    private static StopEntity stop(String stopId) {
        return new StopEntity(
                stopId, stopId, null, StopType.STAND, true,
                10.0, 76.0, 25, null, "test");
    }

    private static RouteStopEntity routeStop(String stopId, int order) {
        return new RouteStopEntity("route", stopId, order, order * 8.0, order * 600L, true);
    }
}
