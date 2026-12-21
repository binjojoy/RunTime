package com.titandev.runtime;

import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.ManualStopPlacement;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ManualStopPlacementTest {

    // ~2.224 km corridor running north along longitude 76.3000.
    private final List<LatLngPoint> corridor = Arrays.asList(
            new LatLngPoint(10.0000, 76.3000),
            new LatLngPoint(10.0100, 76.3000),
            new LatLngPoint(10.0200, 76.3000));

    private static final double CORRIDOR_KM = 2.2239;

    @Test
    public void onRoutePlacementProjectsProgressDistanceAndBaselineOffset() {
        ManualStopPlacement.Result placement = ManualStopPlacement.evaluate(
                10.0100, 76.3000, corridor, CORRIDOR_KM, 300L, null, null);

        assertTrue(placement.isSuccess());
        assertEquals(ManualStopPlacement.Status.OK, placement.status);
        assertFalse(placement.orderConflict);
        assertTrue(placement.distanceOffRouteMeters < 1.0);
        assertEquals(0.5, placement.progressFraction, 0.01);
        assertEquals(1.11195, placement.distanceFromOriginKm, 0.01);
        assertEquals(150L, placement.mapBaselineOffsetSec);
    }

    @Test
    public void acceptsSlightOffsetWithinToleranceAndRejectsFarPlace() {
        ManualStopPlacement.Result nearby = ManualStopPlacement.evaluate(
                10.0100, 76.3005, corridor, CORRIDOR_KM, 300L, null, null);
        assertTrue(nearby.isSuccess());
        assertFalse(nearby.orderConflict);
        assertTrue(nearby.distanceOffRouteMeters > 30.0);
        assertTrue(nearby.distanceOffRouteMeters < ManualStopPlacement.MAX_OFF_ROUTE_METERS);

        ManualStopPlacement.Result far = ManualStopPlacement.evaluate(
                10.0100, 76.3030, corridor, CORRIDOR_KM, 300L, null, null);
        assertFalse(far.isSuccess());
        assertEquals(ManualStopPlacement.Status.OFF_ROUTE, far.status);
        assertTrue(far.distanceOffRouteMeters > ManualStopPlacement.MAX_OFF_ROUTE_METERS);
        assertEquals(0.0, far.distanceFromOriginKm, 0.0);
        assertEquals(0L, far.mapBaselineOffsetSec);
    }

    @Test
    public void rejectsInvalidAndPlaceholderCoordinates() {
        assertFalse(ManualStopPlacement.isValidCoordinate(0.0, 0.0));
        assertFalse(ManualStopPlacement.isValidCoordinate(Double.NaN, 76.3));
        assertFalse(ManualStopPlacement.isValidCoordinate(91.0, 76.3));
        assertFalse(ManualStopPlacement.isValidCoordinate(10.0, 181.0));
        assertTrue(ManualStopPlacement.isValidCoordinate(10.0, 76.3));

        double[][] invalid = {
                {0.0, 0.0},
                {Double.NaN, 76.3},
                {10.0, Double.POSITIVE_INFINITY},
                {-90.5, 76.3}
        };
        for (double[] point : invalid) {
            ManualStopPlacement.Result result = ManualStopPlacement.evaluate(
                    point[0], point[1], corridor, CORRIDOR_KM, 300L, null, null);
            assertFalse(result.isSuccess());
            assertEquals(ManualStopPlacement.Status.INVALID_COORDINATES, result.status);
        }
    }

    @Test
    public void rejectsMissingGeometryInsteadOfFallingBackToMidpointOrEndpoint() {
        ManualStopPlacement.Result nullGeometry = ManualStopPlacement.evaluate(
                10.0100, 76.3000, null, CORRIDOR_KM, 300L, null, null);
        assertEquals(ManualStopPlacement.Status.NO_ROUTE_GEOMETRY, nullGeometry.status);
        assertFalse(nullGeometry.isSuccess());

        ManualStopPlacement.Result tooShort = ManualStopPlacement.evaluate(
                10.0100, 76.3000,
                Collections.singletonList(new LatLngPoint(10.0000, 76.3000)),
                CORRIDOR_KM, 300L, null, null);
        assertEquals(ManualStopPlacement.Status.NO_ROUTE_GEOMETRY, tooShort.status);
        assertFalse(tooShort.isSuccess());
    }

    @Test
    public void detectsOrderConflictsAgainstNeighboringStopsWithinTolerance() {
        double midpointDistanceKm = 1.11195;

        ManualStopPlacement.Result beforePrevious = ManualStopPlacement.evaluate(
                10.0100, 76.3000, corridor, CORRIDOR_KM, 600L,
                midpointDistanceKm + 0.10, midpointDistanceKm + 0.50);
        assertTrue(beforePrevious.isSuccess());
        assertTrue(beforePrevious.orderConflict);

        ManualStopPlacement.Result afterNext = ManualStopPlacement.evaluate(
                10.0100, 76.3000, corridor, CORRIDOR_KM, 600L,
                0.50, midpointDistanceKm - 0.10);
        assertTrue(afterNext.isSuccess());
        assertTrue(afterNext.orderConflict);

        ManualStopPlacement.Result withinTolerance = ManualStopPlacement.evaluate(
                10.0100, 76.3000, corridor, CORRIDOR_KM, 600L,
                midpointDistanceKm + 0.04, midpointDistanceKm - 0.04);
        assertTrue(withinTolerance.isSuccess());
        assertFalse(withinTolerance.orderConflict);
    }

    @Test
    public void baselineOffsetFallsBackToProgressWhenDistanceIsUnavailable() {
        assertEquals(150L, ManualStopPlacement.computeBaselineOffsetSec(
                0.0, 0.5, 0.0, 300L));
        assertEquals(750L, ManualStopPlacement.computeBaselineOffsetSec(
                5.0, 1.0, 2.0, 300L));
        assertEquals(0L, ManualStopPlacement.computeBaselineOffsetSec(
                Double.NaN, Double.NaN, Double.NaN, 300L));
    }

    @Test
    public void selectedLocationFormatUsesStableNumericFormatting() {
        assertEquals("Central Stand (10.010000, 76.300000)",
                ManualStopPlacement.formatSelectedLocation("Central Stand", 10.01, 76.3));
    }
}
