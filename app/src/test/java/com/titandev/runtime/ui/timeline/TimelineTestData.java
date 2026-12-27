package com.titandev.runtime.ui.timeline;

import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.tracking.TrackingSessionStore;

final class TimelineTestData {

    private TimelineTestData() {
    }

    static TimelineViewModel.TimelineStopItem item(
            int sequence,
            String name,
            String stopCode,
            double km,
            boolean isMain,
            TrackingSessionStore.LiveStopSnapshot live,
            long baselineReach,
            long baselineLeave) {
        String stopId = "stop-" + sequence;
        StopEntity stop = new StopEntity(
                stopId,
                name,
                stopCode,
                isMain ? StopType.STAND : StopType.PASSING_STOP,
                isMain,
                10.0 + sequence,
                76.0 + sequence,
                25,
                null,
                "test");
        RouteStopEntity routeStop = new RouteStopEntity(
                "route-1",
                stopId,
                sequence,
                km,
                sequence * 600L,
                isMain);
        EtaPredictionEngine.StopEtaPrediction prediction = null;
        if (baselineReach > 0L || baselineLeave > 0L) {
            prediction = new EtaPredictionEngine.StopEtaPrediction(
                    stopId,
                    baselineReach,
                    baselineLeave,
                    baselineReach,
                    baselineLeave,
                    baselineReach,
                    baselineLeave,
                    2L,
                    true,
                    4);
        }
        return new TimelineViewModel.TimelineStopItem(
                stop,
                routeStop,
                prediction,
                TimelineViewModel.NodeStatus.UPCOMING,
                HaltReason.NONE,
                live);
    }
}
