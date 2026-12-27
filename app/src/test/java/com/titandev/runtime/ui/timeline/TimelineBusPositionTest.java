package com.titandev.runtime.ui.timeline;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TimelineBusPositionTest {

    private static final double EPS = 1e-6;

    @Test
    public void markerSitsOnActiveStopAtOriginOrTerminal() {
        double[] stops = {0.0, 4.0, 11.0, 20.0};

        TimelineBusPosition.Position origin =
                TimelineBusPosition.compute(0, stops, 0.0);
        assertEquals(0, origin.fromIndex);
        assertEquals(0, origin.toIndex);
        assertEquals(0f, origin.fraction, 0f);

        TimelineBusPosition.Position terminal =
                TimelineBusPosition.compute(3, stops, 20.0);
        assertEquals(2, terminal.fromIndex);
        assertEquals(3, terminal.toIndex);
        assertEquals(1f, terminal.fraction, 1e-5f);
    }

    @Test
    public void markerInterpolatesAlongRealCorridorDistanceBetweenStops() {
        double[] stops = {0.0, 4.0, 11.0, 20.0};

        TimelineBusPosition.Position quarter =
                TimelineBusPosition.compute(2, stops, 5.75);
        assertEquals(1, quarter.fromIndex);
        assertEquals(2, quarter.toIndex);
        assertEquals(0.25f, quarter.fraction, 1e-5f);

        TimelineBusPosition.Position threeQuarters =
                TimelineBusPosition.compute(2, stops, 9.25);
        assertEquals(1, threeQuarters.fromIndex);
        assertEquals(2, threeQuarters.toIndex);
        assertEquals(0.75f, threeQuarters.fraction, 1e-5f);

        float y = TimelineBusPosition.interpolate(200f, 360f, quarter.fraction);
        assertEquals(240f, y, 0.01f);
    }

    @Test
    public void markerClampsAndFallsBackHonestlyWhenDistanceIsUnavailable() {
        double[] stops = {0.0, 4.0, 11.0};

        TimelineBusPosition.Position behind =
                TimelineBusPosition.compute(1, stops, -2.0);
        assertEquals(1, behind.fromIndex);
        assertEquals(1, behind.toIndex);

        TimelineBusPosition.Position past =
                TimelineBusPosition.compute(2, stops, 50.0);
        assertEquals(1, past.fromIndex);
        assertEquals(2, past.toIndex);
        assertEquals(1f, past.fraction, 1e-6f);

        TimelineBusPosition.Position missing =
                TimelineBusPosition.compute(2, stops, Double.NaN);
        assertEquals(2, missing.fromIndex);
        assertEquals(2, missing.toIndex);

        TimelineBusPosition.Position zeroOnLaterStop =
                TimelineBusPosition.compute(2, stops, 0.0);
        assertEquals(2, zeroOnLaterStop.fromIndex);
        assertEquals(2, zeroOnLaterStop.toIndex);

        assertTrue(Double.isNaN(TimelineBusPosition.interpolate(
                Float.NaN, 100f, 0.5f)));
        TimelineBusPosition.Position outOfRange =
                TimelineBusPosition.compute(-1, stops, 2.0);
        assertEquals(-1, outOfRange.fromIndex);
        assertEquals(-1, outOfRange.toIndex);
    }

    @Test
    public void interpolateClampsFractionAndHandlesEqualAnchors() {
        assertEquals(280f, TimelineBusPosition.interpolate(200f, 360f, 0.5f), EPS);
        assertEquals(360f, TimelineBusPosition.interpolate(200f, 360f, 2f), EPS);
        assertEquals(200f, TimelineBusPosition.interpolate(200f, 360f, -1f), EPS);
        assertEquals(120f, TimelineBusPosition.interpolate(120f, 120f, 0.5f), EPS);
    }

    @Test
    public void railFillFractionStopsGreenAtLiveBusMarker() {
        assertEquals(0f, TimelineBusPosition.railFillFraction(100f, 200f, 100f), 1e-6f);
        assertEquals(0.25f, TimelineBusPosition.railFillFraction(100f, 200f, 125f), 1e-6f);
        assertEquals(1f, TimelineBusPosition.railFillFraction(100f, 200f, 200f), 1e-6f);
        assertEquals(0f, TimelineBusPosition.railFillFraction(100f, 200f, 40f), 1e-6f);
        assertEquals(1f, TimelineBusPosition.railFillFraction(100f, 200f, 260f), 1e-6f);
        assertEquals(0f, TimelineBusPosition.railFillFraction(100f, 100f, 100f), 1e-6f);
        assertEquals(0f, TimelineBusPosition.railFillFraction(100f, 200f, Float.NaN), 1e-6f);
        assertEquals(0f, TimelineBusPosition.railFillFraction(Float.NaN, 200f, 150f), 1e-6f);
    }

    @Test
    public void smoothApproachConvergesMonotonicallyAndHandlesInvalidInput() {
        float value = 0f;
        for (int i = 0; i < 200; i++) {
            float next = TimelineBusPosition.smoothApproach(value, 100f, 0.016f, 0.4f);
            assertTrue(next >= value);
            assertTrue(next <= 100f);
            value = next;
        }
        assertEquals(100f, value, 0.05f);

        assertEquals(10f, TimelineBusPosition.smoothApproach(10f, 100f, 0f, 0.4f), 1e-6f);
        assertEquals(10f, TimelineBusPosition.smoothApproach(
                10f, Float.NaN, 0.016f, 0.4f), 1e-6f);
        assertEquals(100f, TimelineBusPosition.smoothApproach(
                Float.NaN, 100f, 0.016f, 0.4f), 1e-6f);

        float firstFrame = TimelineBusPosition.smoothApproach(0f, 100f, 0.016f, 0.4f);
        assertTrue(firstFrame > 0f && firstFrame < 100f);
        float clampedLongFrame = TimelineBusPosition.smoothApproach(0f, 100f, 5f, 0.4f);
        float maxStepFrame = TimelineBusPosition.smoothApproach(0f, 100f, 0.1f, 0.4f);
        assertEquals(maxStepFrame, clampedLongFrame, 1e-6f);
    }
}
