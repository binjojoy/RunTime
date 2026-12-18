package com.titandev.runtime;

import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.RouteSnapper;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteSnapperTest {

    private final List<LatLngPoint> corridor = Arrays.asList(
            new LatLngPoint(10.0000, 76.3000),
            new LatLngPoint(10.0100, 76.3000),
            new LatLngPoint(10.0200, 76.3000)
    );

    private final List<RouteSnapper.StopNode> stops = Arrays.asList(
            new RouteSnapper.StopNode("s0", 10.0000, 76.3000, 0.0),
            new RouteSnapper.StopNode("s1", 10.0100, 76.3000, 1.11),
            new RouteSnapper.StopNode("s2", 10.0200, 76.3000, 2.22)
    );

    @Test
    public void snap_midpoint_returnsHalfProgressAndOnRoute() {
        RouteSnapper.SnapResult result = RouteSnapper.snap(10.0100, 76.3001, corridor, stops);

        assertFalse(result.offRoute);
        assertEquals(0.5, result.progressFraction, 0.05);
        assertEquals(1, result.nearestStopIndex);
        assertTrue(result.distanceOffRouteMeters < 30.0);
    }

    @Test
    public void snap_midRouteBoarding_snapsDirectlyToSecondSegment() {
        RouteSnapper.SnapResult result = RouteSnapper.snap(10.0150, 76.3000, corridor, stops);

        assertFalse(result.offRoute);
        assertEquals(1, result.currentSegmentIndex);
        assertEquals(0.75, result.progressFraction, 0.05);
    }

    @Test
    public void snap_farOffRoute_flagsOffRouteOver120m() {
        // ~0.003 deg longitude at lat 10 is ~330m
        RouteSnapper.SnapResult result = RouteSnapper.snap(10.0100, 76.3030, corridor, stops);

        assertTrue(result.offRoute);
        assertTrue(result.distanceOffRouteMeters > RouteSnapper.OFF_ROUTE_THRESHOLD_METERS);
    }
}
