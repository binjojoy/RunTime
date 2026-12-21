package com.titandev.runtime.ui.timeline;

import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;

public class TimelineStopVisibilityTest {

    @Test
    public void passingStopsAreHiddenUntilTheirPreviousMainStopIsExpanded() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                item(0, StopType.STAND, true),
                item(1, StopType.PASSING_STOP, false),
                item(2, StopType.MAJOR_HUB, true),
                item(3, StopType.PASSING_STOP, false),
                item(4, StopType.STAND, false));

        assertEquals(Arrays.asList(0, 2, 4), sequenceOrders(
                TimelineStopVisibility.filter(stops, Collections.emptySet())));
        assertEquals(Arrays.asList(0, 1, 2, 4), sequenceOrders(
                TimelineStopVisibility.filter(stops, new HashSet<>(Collections.singletonList(0)))));
    }

    @Test
    public void routesWithoutMainStopsKeepTheirExistingTimelineVisible() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                item(0, StopType.PASSING_STOP, false),
                item(1, StopType.PASSING_STOP, false));

        assertEquals(Arrays.asList(0, 1), sequenceOrders(
                TimelineStopVisibility.filter(stops, Collections.emptySet())));
    }

    private static TimelineViewModel.TimelineStopItem item(
            int sequence, StopType stopType, boolean isMain) {
        String stopId = "stop-" + sequence;
        StopEntity stop = new StopEntity(
                stopId, stopId, null, stopType, isMain,
                10.0, 76.0, 25, null, "test");
        RouteStopEntity routeStop = new RouteStopEntity(
                "route", stopId, sequence, sequence, sequence * 60L, isMain);
        return new TimelineViewModel.TimelineStopItem(
                stop, routeStop, null, TimelineViewModel.NodeStatus.UPCOMING, HaltReason.NONE);
    }

    private static List<Integer> sequenceOrders(
            List<TimelineViewModel.TimelineStopItem> items) {
        return items.stream()
                .map(item -> item.routeStop.sequenceOrder)
                .collect(Collectors.toList());
    }
}
