package com.titandev.runtime;

import com.titandev.runtime.domain.GpsSimulationPath;
import com.titandev.runtime.domain.LatLngPoint;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GpsSimulationPathTest {

    private static List<LatLngPoint> straightLine() {
        // Roughly 1.1 km northward along a constant longitude.
        return Arrays.asList(
                new LatLngPoint(10.0000, 76.3000),
                new LatLngPoint(10.0050, 76.3000),
                new LatLngPoint(10.0100, 76.3000));
    }

    @Test
    public void validPolyline_positionsClampAndInterpolate() {
        GpsSimulationPath path = new GpsSimulationPath(straightLine());
        assertTrue(path.isValid());
        assertTrue(path.getTotalLengthMeters() > 1000.0);

        GpsSimulationPath.Position start = path.positionAt(-50.0);
        assertEquals(10.0000, start.latitude, 1e-6);
        assertEquals(76.3000, start.longitude, 1e-6);

        GpsSimulationPath.Position middle = path.positionAt(path.getTotalLengthMeters() / 2.0);
        assertEquals(10.0050, middle.latitude, 1e-4);
        assertEquals(76.3000, middle.longitude, 1e-6);
        assertEquals(0.0, middle.bearingDegrees, 0.5);

        GpsSimulationPath.Position end = path.positionAt(path.getTotalLengthMeters() + 500.0);
        assertEquals(10.0100, end.latitude, 1e-6);
        assertEquals(76.3000, end.longitude, 1e-6);
    }

    @Test
    public void invalidOrShortPolylines_areRejected() {
        assertFalse(new GpsSimulationPath(Collections.emptyList()).isValid());
        assertFalse(new GpsSimulationPath(Collections.singletonList(
                new LatLngPoint(10.0, 76.3))).isValid());
        assertEquals(0.0, new GpsSimulationPath(Collections.emptyList())
                .positionAt(100.0).latitude, 0.0);
    }

    @Test
    public void invalidAndDuplicatePoints_areDroppedBeforePathCalculation() {
        List<LatLngPoint> points = new ArrayList<>();
        points.add(new LatLngPoint(10.0000, 76.3000));
        points.add(new LatLngPoint(10.0000, 76.3000));
        points.add(new LatLngPoint(Double.NaN, 76.3));
        points.add(new LatLngPoint(0.0, 0.0));
        points.add(new LatLngPoint(10.0020, 76.3000));
        GpsSimulationPath path = new GpsSimulationPath(points);
        assertTrue(path.isValid());
        assertTrue(path.getTotalLengthMeters() > 150.0);
        assertTrue(path.getTotalLengthMeters() < 300.0);
    }

    @Test
    public void coordinateValidation_rejectsOutOfRangeAndNullIsland() {
        assertTrue(GpsSimulationPath.isValidCoordinate(10.0, 76.3));
        assertFalse(GpsSimulationPath.isValidCoordinate(0.0, 0.0));
        assertFalse(GpsSimulationPath.isValidCoordinate(91.0, 76.3));
        assertFalse(GpsSimulationPath.isValidCoordinate(10.0, -181.0));
        assertFalse(GpsSimulationPath.isValidCoordinate(Double.NaN, 76.3));
    }

    @Test
    public void initialBearing_pointsNorthAndEast() {
        double north = GpsSimulationPath.initialBearingDegrees(
                new LatLngPoint(10.0, 76.3), new LatLngPoint(10.1, 76.3));
        assertEquals(0.0, north, 0.5);
        double east = GpsSimulationPath.initialBearingDegrees(
                new LatLngPoint(10.0, 76.3), new LatLngPoint(10.0, 76.4));
        assertEquals(90.0, east, 0.5);
    }
}
