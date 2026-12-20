package com.titandev.runtime.data.map;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class OsmMapProviderTest {

    @Test
    public void boundingBoxUsesSouthWestNorthEastOrder() {
        String filter = OsmMapProvider.buildOverpassBoundingBoxFilter(
                10.04900, 76.33933, 10.13186, 76.63613);

        assertEquals("10.04900,76.33933,10.13186,76.63613", filter);
    }

    @Test
    public void aroundFilterKeepsLatitudeLongitudeOrder() {
        String query = OsmMapProvider.buildOverpassStopQuery(
                "around:80,10.10709,76.35601");

        assertTrue(query.contains("around:80,10.10709,76.35601"));
    }

    @Test
    public void stopQueryExpandsStopAreaRelationsWithoutRouteRelations() {
        String query = OsmMapProvider.buildOverpassStopQuery(
                "10.04900,76.33933,10.13186,76.63613");

        assertTrue(query.contains("relation[\"public_transport\"=\"stop_area\"]"));
        assertTrue(query.contains(">;out body center"));
        assertFalse(query.contains("relation[\"route\"=\"bus\"]"));
        assertFalse(query.contains("relation[\"route\"=\"route_master\"]"));
    }
}
