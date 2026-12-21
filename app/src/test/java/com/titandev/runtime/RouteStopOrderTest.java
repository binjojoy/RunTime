package com.titandev.runtime;

import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.RouteStopOrder;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteStopOrderTest {

    private final List<LatLngPoint> corridor = Arrays.asList(
            new LatLngPoint(10.0000, 76.3000),
            new LatLngPoint(10.0100, 76.3000),
            new LatLngPoint(10.0200, 76.3000));

    private static final double CORRIDOR_KM = 2.2239;

    private static CorridorStop stop(String id, String name, String code, StopType type,
                                     double lat, double lon, int sequence,
                                     double distanceKm, long offsetSec,
                                     boolean hasCoordinates, String status) {
        return new CorridorStop(
                id, name, code, type, type != StopType.PASSING_STOP,
                lat, lon, sequence, distanceKm, offsetSec,
                "manual", hasCoordinates, status);
    }

    @Test
    public void recalculateRecomputesSequenceProjectionDistanceAndBaselineOffset() {
        List<CorridorStop> reordered = Arrays.asList(
                stop("north", "North", null, StopType.PASSING_STOP,
                        10.0200, 76.3000, 0, 0.0, 0L, true, "manual_place_projected"),
                stop("mid", "Middle", "mid", StopType.STAND,
                        10.0100, 76.3001, 0, 0.0, 0L, true, "manual_place_projected"),
                stop("south", "South", null, StopType.PASSING_STOP,
                        10.0000, 76.3000, 0, 9.9, 0L, true, "mapped_bus_stop"));

        List<CorridorStop> result = RouteStopOrder.recalculate(
                reordered, corridor, CORRIDOR_KM, 600L);

        assertEquals(3, result.size());
        for (int index = 0; index < result.size(); index++) {
            assertEquals(index, result.get(index).sequenceOrder);
        }

        CorridorStop north = result.get(0);
        CorridorStop mid = result.get(1);
        CorridorStop south = result.get(2);

        assertEquals("MID", mid.stopCode);
        assertNull(north.stopCode);

        assertEquals(2.2239, north.distanceFromOriginKm, 0.01);
        assertEquals(1.11195, mid.distanceFromOriginKm, 0.01);
        assertEquals(0.0, south.distanceFromOriginKm, 0.01);

        assertEquals(600L, north.mapBaselineOffsetSec);
        assertEquals(300L, mid.mapBaselineOffsetSec);
        assertEquals(0L, south.mapBaselineOffsetSec);

        assertTrue(north.hasCoordinates);
        assertTrue(mid.hasCoordinates);
        assertTrue(south.hasCoordinates);
        assertEquals("manual_place_projected", mid.coordinateStatus);
    }

    @Test
    public void recalculateNeverSnapsUnresolvedZeroPlaceholders() {
        CorridorStop unresolved = stop(
                "unresolved", "Unmapped", "bad", StopType.STAND,
                0.0, 0.0, 4, 0.5, 100L, false, "mapped_bus_stop");

        List<CorridorStop> result = RouteStopOrder.recalculate(
                Arrays.asList(unresolved), corridor, CORRIDOR_KM, 600L);

        CorridorStop updated = result.get(0);
        assertFalse(updated.hasCoordinates);
        assertEquals(0.0, updated.latitude, 0.0);
        assertEquals(0.0, updated.longitude, 0.0);
        assertEquals("unresolved", updated.coordinateStatus);
        assertEquals(0.5, updated.distanceFromOriginKm, 1e-9);
        assertEquals(Math.round((0.5 / CORRIDOR_KM) * 600.0), updated.mapBaselineOffsetSec);
        assertEquals("BAD", updated.stopCode);
        assertEquals(0, updated.sequenceOrder);
    }

    @Test
    public void recalculateMarksFlaggedInvalidCoordinatesWithoutUsingPlaceholder() {
        CorridorStop invalid = stop(
                "invalid", "Invalid pin", null, StopType.PASSING_STOP,
                0.0, 0.0, 0, 0.75, 0L, true, "manual_place_projected");

        List<CorridorStop> result = RouteStopOrder.recalculate(
                Arrays.asList(invalid), corridor, CORRIDOR_KM, 600L);

        CorridorStop updated = result.get(0);
        assertFalse(updated.hasCoordinates);
        assertEquals("invalid_coordinates", updated.coordinateStatus);
        assertEquals(0.75, updated.distanceFromOriginKm, 1e-9);
    }

    @Test
    public void recalculateWithoutGeometryKeepsCoordinatesAndProgress() {
        CorridorStop mapped = stop(
                "mapped", "Mapped", "A", StopType.STAND,
                10.0100, 76.3000, 5, 1.25, 10L, true, "manual_place_projected");

        List<CorridorStop> result = RouteStopOrder.recalculate(
                Arrays.asList(mapped), null, CORRIDOR_KM, 600L);

        CorridorStop updated = result.get(0);
        assertTrue(updated.hasCoordinates);
        assertEquals(10.0100, updated.latitude, 1e-9);
        assertEquals(76.3000, updated.longitude, 1e-9);
        assertEquals(1.25, updated.distanceFromOriginKm, 1e-9);
        assertEquals(Math.round((1.25 / CORRIDOR_KM) * 600.0), updated.mapBaselineOffsetSec);
    }
}
