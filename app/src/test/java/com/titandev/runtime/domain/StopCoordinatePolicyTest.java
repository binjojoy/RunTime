package com.titandev.runtime.domain;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StopCoordinatePolicyTest {

    private static final double LAT = 10.0;
    private static final double LON = 76.3;

    @Test
    public void classifiesMissingAndInvalidCoordinatesAsUnresolved() {
        assertEquals(StopCoordinatePolicy.Quality.UNRESOLVED,
                StopCoordinatePolicy.classify(false, LAT, LON, "mapped_bus_stop"));
        assertEquals(StopCoordinatePolicy.Quality.UNRESOLVED,
                StopCoordinatePolicy.classify(true, 0.0, 0.0, "mapped_bus_stop"));
        assertEquals(StopCoordinatePolicy.Quality.UNRESOLVED,
                StopCoordinatePolicy.classify(true, 91.0, LON, "mapped_bus_stop"));
        assertEquals(StopCoordinatePolicy.Quality.UNRESOLVED,
                StopCoordinatePolicy.classify(true, LAT, LON, "unresolved"));
        assertEquals(StopCoordinatePolicy.Quality.UNRESOLVED,
                StopCoordinatePolicy.classify(true, LAT, LON, "invalid_coordinates"));
    }

    @Test
    public void classifiesQualityStatuses() {
        assertEquals(StopCoordinatePolicy.Quality.MAPPED,
                StopCoordinatePolicy.classify(true, LAT, LON, "mapped_bus_stop"));
        assertEquals(StopCoordinatePolicy.Quality.MAPPED,
                StopCoordinatePolicy.classify(true, LAT, LON, "mapped_bus_station"));
        assertEquals(StopCoordinatePolicy.Quality.MAPPED,
                StopCoordinatePolicy.classify(true, LAT, LON, "manual_place_projected"));
        assertEquals(StopCoordinatePolicy.Quality.MAPPED,
                StopCoordinatePolicy.classify(true, LAT, LON, "manual_adjusted"));
        assertEquals(StopCoordinatePolicy.Quality.MAPPED,
                StopCoordinatePolicy.classify(true, LAT, LON, null));
        assertEquals(StopCoordinatePolicy.Quality.APPROXIMATE,
                StopCoordinatePolicy.classify(true, LAT, LON, "approximate_anchor"));
        assertEquals(StopCoordinatePolicy.Quality.APPROXIMATE,
                StopCoordinatePolicy.classify(true, LAT, LON, "approximate_poi_anchor"));
        assertEquals(StopCoordinatePolicy.Quality.APPROXIMATE,
                StopCoordinatePolicy.classify(true, LAT, LON, "approximate_locality_anchor"));
        assertEquals(StopCoordinatePolicy.Quality.APPROXIMATE,
                StopCoordinatePolicy.classify(true, LAT, LON, "gtfs_map_anchor"));
        assertEquals(StopCoordinatePolicy.Quality.APPROXIMATE,
                StopCoordinatePolicy.classify(true, LAT, LON, "candidate_match"));
        assertEquals(StopCoordinatePolicy.Quality.APPROXIMATE,
                StopCoordinatePolicy.classify(true, LAT, LON, "multiple_platform_candidate"));
        assertEquals(StopCoordinatePolicy.Quality.APPROXIMATE,
                StopCoordinatePolicy.classify(true, LAT, LON, "unknown_status"));
        assertEquals(StopCoordinatePolicy.Quality.CONFLICT,
                StopCoordinatePolicy.classify(true, LAT, LON, "route_geometry_conflict"));
        assertEquals(StopCoordinatePolicy.Quality.CONFLICT,
                StopCoordinatePolicy.classify(true, LAT, LON, "location_conflict"));
        assertEquals(StopCoordinatePolicy.Quality.CONFLICT,
                StopCoordinatePolicy.classify(true, LAT, LON, "manual_confirmation_required"));
    }

    @Test
    public void matchTargetsAndSurveyGradeDistinctions() {
        assertTrue(StopCoordinatePolicy.isGpsMatchTarget(true, LAT, LON, "mapped_bus_stop"));
        assertTrue(StopCoordinatePolicy.isGpsMatchTarget(true, LAT, LON, "approximate_anchor"));
        assertFalse(StopCoordinatePolicy.isGpsMatchTarget(true, LAT, LON, "route_geometry_conflict"));
        assertFalse(StopCoordinatePolicy.isGpsMatchTarget(false, LAT, LON, "mapped_bus_stop"));
        assertFalse(StopCoordinatePolicy.isGpsMatchTarget(true, 0.0, 0.0, "mapped_bus_stop"));

        assertTrue(StopCoordinatePolicy.isSurveyGrade(true, LAT, LON, "mapped_bus_stop"));
        assertFalse(StopCoordinatePolicy.isSurveyGrade(true, LAT, LON, "approximate_anchor"));
        assertFalse(StopCoordinatePolicy.isSurveyGrade(true, LAT, LON, "route_geometry_conflict"));

        assertTrue(StopCoordinatePolicy.hasPin(true, LAT, LON, "route_geometry_conflict"));
        assertFalse(StopCoordinatePolicy.hasPin(false, LAT, LON, "mapped_bus_stop"));
        assertFalse(StopCoordinatePolicy.isUsableAnchor(true, LAT, LON, "route_geometry_conflict"));
        assertTrue(StopCoordinatePolicy.isUsableAnchor(true, LAT, LON, "approximate_anchor"));
    }

    @Test
    public void approximateAnchorsUseWidenedMatchTolerance() {
        assertEquals(80.0, StopCoordinatePolicy.matchRadiusMeters(
                StopCoordinatePolicy.Quality.MAPPED, 80.0), 0.0);
        assertEquals(150.0, StopCoordinatePolicy.matchRadiusMeters(
                StopCoordinatePolicy.Quality.APPROXIMATE, 80.0), 0.0);
        assertEquals(200.0, StopCoordinatePolicy.matchRadiusMeters(
                StopCoordinatePolicy.Quality.APPROXIMATE, 200.0), 0.0);
        assertEquals(0.0, StopCoordinatePolicy.matchRadiusMeters(
                StopCoordinatePolicy.Quality.CONFLICT, 80.0), 0.0);
        assertEquals(0.0, StopCoordinatePolicy.matchRadiusMeters(
                StopCoordinatePolicy.Quality.UNRESOLVED, 80.0), 0.0);

        assertEquals(150.0, StopCoordinatePolicy.matchRadiusMeters(
                true, LAT, LON, "approximate_anchor", 80.0), 0.0);
        assertEquals(0.0, StopCoordinatePolicy.matchRadiusMeters(
                true, LAT, LON, "route_geometry_conflict", 80.0), 0.0);
    }

    @Test
    public void normalizesStatusWithoutPromotingMissingOrInvalidPins() {
        assertEquals("unresolved", StopCoordinatePolicy.normalizeStatus(
                false, 0.0, 0.0, "mapped_bus_stop"));
        assertEquals("unresolved", StopCoordinatePolicy.normalizeStatus(
                false, 0.0, 0.0, null));
        assertEquals("invalid_coordinates", StopCoordinatePolicy.normalizeStatus(
                true, 0.0, 0.0, "mapped_bus_stop"));
        assertEquals("mapped_bus_stop", StopCoordinatePolicy.normalizeStatus(
                true, LAT, LON, null));
        assertEquals("mapped_bus_station", StopCoordinatePolicy.normalizeStatus(
                true, LAT, LON, "mapped_bus_station"));
        assertEquals("approximate_anchor", StopCoordinatePolicy.normalizeStatus(
                true, LAT, LON, "approximate_anchor"));
        assertEquals("route_geometry_conflict", StopCoordinatePolicy.normalizeStatus(
                true, LAT, LON, "route_geometry_conflict"));
        assertEquals("unresolved", StopCoordinatePolicy.normalizeStatus(
                false, 0.0, 0.0, "unresolved"));
    }
}
