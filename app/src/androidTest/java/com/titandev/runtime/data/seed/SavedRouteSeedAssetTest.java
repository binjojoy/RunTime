package com.titandev.runtime.data.seed;

import android.content.res.AssetManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class SavedRouteSeedAssetTest {

    private static final List<String> EXPECTED_ROUTE_IDS = Arrays.asList(
            "cherai_np_via_ksrtc",
            "cherai_np_via_municipal",
            "np_cherai_via_municipal",
            "cherai_highcourt_via_vypin",
            "highcourt_cherai_via_vypin",
            "cherai_highcourt_direct",
            "highcourt_cherai_direct",
            "aluva_np_ksrtc",
            "np_aluva_ksrtc",
            "aluva_kothamangalam",
            "kothamangalam_aluva");

    private static final int[] EXPECTED_STOP_COUNTS = {
            15, 15, 15, 57, 57, 54, 54, 35, 35, 49, 44
    };

    private static AssetManager assets() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
    }

    @Test
    public void packagedRoutesLoadAndAreSaveable() throws IOException {
        SavedRouteSeed.Document document = SavedRouteSeed.load(assets());

        assertEquals(11, document.routes.size());
        for (SavedRouteSeed.Route route : document.routes) {
            assertTrue(route.routeId, route.isSaveable());
        }
    }

    @Test
    public void packagedAssetKeepsOrderedCorridorsAndHonestUnresolvedStops() throws IOException {
        SavedRouteSeed.Document document = SavedRouteSeed.load(assets());

        assertEquals(1, document.schemaVersion);
        assertEquals("\u00a9 OpenStreetMap contributors", document.attribution);
        assertEquals(11, document.routes.size());

        List<String> routeIds = new ArrayList<>();
        int totalStops = 0;
        int approximateStops = 0;
        int geometryConflictStops = 0;
        for (int routeIndex = 0; routeIndex < document.routes.size(); routeIndex++) {
            SavedRouteSeed.Route route = document.routes.get(routeIndex);
            routeIds.add(route.routeId);
            assertTrue(route.routeId, route.isSaveable());
            assertTrue(route.routeId, route.geometryComplete);
            assertNotNull(route.routeId, route.routePolylineEncoded);
            assertFalse(route.routeId, route.routePolylineEncoded.trim().isEmpty());
            assertNotNull(route.routeId, route.totalDistanceKm);
            assertTrue(route.routeId, route.totalDistanceKm > 0.0);
            assertNotNull(route.routeId, route.mapBaselineDurationSec);
            assertTrue(route.routeId, route.mapBaselineDurationSec >= 0L);

            List<SavedRouteSeed.Stop> stops = route.stops;
            assertNotNull(route.routeId, stops);
            assertEquals(route.routeId, EXPECTED_STOP_COUNTS[routeIndex], stops.size());
            totalStops += stops.size();

            SavedRouteSeed.Stop first = stops.get(0);
            SavedRouteSeed.Stop last = stops.get(stops.size() - 1);
            assertTrue(route.routeId, first.latitude != null && first.longitude != null);
            assertTrue(route.routeId, last.latitude != null && last.longitude != null);
            assertEndpointType(route.routeId, first);
            assertEndpointType(route.routeId, last);

            Set<String> stopIds = new HashSet<>();
            long previousOffsetSec = -1L;
            double previousDistanceKm = -1.0;
            for (int stopIndex = 0; stopIndex < stops.size(); stopIndex++) {
                SavedRouteSeed.Stop stop = stops.get(stopIndex);
                assertNotNull(route.routeId + "#" + stopIndex, stop);
                assertEquals(route.routeId + "#" + stopIndex, stopIndex, stop.sequenceOrder);
                assertNotNull(route.routeId + "#" + stopIndex, stop.stopId);
                assertTrue(route.routeId + "#" + stopIndex, stopIds.add(stop.stopId));
                assertNotNull(route.routeId + "#" + stopIndex, stop.stopType);
                StopType stopType = StopType.valueOf(stop.stopType);
                assertEquals(route.routeId + "#" + stopIndex,
                        stopType != StopType.PASSING_STOP, stop.isMain);
                assertEquals(route.routeId + "#" + stopIndex,
                        stop.latitude == null, stop.longitude == null);
                assertNotNull(route.routeId + "#" + stopIndex, stop.mapBaselineOffsetSec);
                assertNotNull(route.routeId + "#" + stopIndex, stop.distanceFromOriginKm);
                assertTrue(route.routeId + "#" + stopIndex,
                        Double.isFinite(stop.distanceFromOriginKm));
                assertTrue(route.routeId + "#" + stopIndex,
                        stop.mapBaselineOffsetSec >= previousOffsetSec);
                assertTrue(route.routeId + "#" + stopIndex,
                        stop.distanceFromOriginKm >= previousDistanceKm);
                previousOffsetSec = stop.mapBaselineOffsetSec;
                previousDistanceKm = stop.distanceFromOriginKm;

                if (stopIndex == 0) {
                    assertEquals(route.routeId, 0L, stop.mapBaselineOffsetSec.longValue());
                    assertEquals(route.routeId, 0.0, stop.distanceFromOriginKm, 0.0);
                }
                if (stopIndex == stops.size() - 1) {
                    assertEquals(route.routeId,
                            route.mapBaselineDurationSec.longValue(),
                            stop.mapBaselineOffsetSec.longValue());
                    assertEquals(route.routeId, route.totalDistanceKm,
                            stop.distanceFromOriginKm, 0.001);
                }

                if (stop.latitude == null) {
                    assertEquals(route.routeId + "#" + stopIndex,
                            "coords_missing", stop.resolution);
                    assertEquals(route.routeId + "#" + stopIndex,
                            "unresolved", stop.coordinateStatus);
                    assertTrue(route.routeId + "#" + stopIndex,
                            stopIndex > 0 && stopIndex < stops.size() - 1);
                } else {
                    assertEquals(route.routeId + "#" + stopIndex,
                            "resolved", stop.resolution);
                    assertTrue(route.routeId + "#" + stopIndex,
                            stop.latitude >= -90.0 && stop.latitude <= 90.0);
                    assertTrue(route.routeId + "#" + stopIndex,
                            stop.longitude >= -180.0 && stop.longitude <= 180.0);
                }

                if (stop.coordinateStatus != null) {
                    if (stop.coordinateStatus.startsWith("approximate_")) {
                        approximateStops++;
                    }
                    if ("route_geometry_conflict".equals(stop.coordinateStatus)) {
                        geometryConflictStops++;
                    }
                }
            }
        }

        assertEquals(EXPECTED_ROUTE_IDS, routeIds);
        assertEquals(430, totalStops);
        assertEquals(31, approximateStops);
        assertEquals(3, geometryConflictStops);

        SavedRouteSeed.Route aluvaKothamangalam = document.routes.get(9);
        assertEquals("aluva_kothamangalam", aluvaKothamangalam.routeId);
        assertEquals(
                Arrays.asList(
                        "Onnam Mile",
                        "Vaidyasala",
                        "Kuruppampady Hospital",
                        "Millupady",
                        "Thangalam"),
                aluvaKothamangalam.getUnresolvedStopNames());

        SavedRouteSeed.Route kothamangalamAluva = document.routes.get(10);
        assertEquals("kothamangalam_aluva", kothamangalamAluva.routeId);
        assertEquals(
                Arrays.asList(
                        "Thangalam",
                        "Millupady",
                        "Kuruppampady Hospital",
                        "Vaidyasala",
                        "Onnam Mile"),
                kothamangalamAluva.getUnresolvedStopNames());

        for (SavedRouteSeed.Route route : document.routes) {
            if (!"aluva_kothamangalam".equals(route.routeId)
                    && !"kothamangalam_aluva".equals(route.routeId)) {
                assertTrue(route.routeId, route.getUnresolvedStopNames().isEmpty());
            }
        }

        SavedRouteSeed.Route conflicted = document.routes.get(3);
        assertEquals("cherai_highcourt_via_vypin", conflicted.routeId);
        List<String> conflictNames = new ArrayList<>();
        for (SavedRouteSeed.Stop stop : conflicted.stops) {
            if ("route_geometry_conflict".equals(stop.coordinateStatus)) {
                conflictNames.add(stop.name);
            }
        }
        assertEquals(
                Arrays.asList("Panikkaru Padi", "Government School Pady", "Vypin"),
                conflictNames);
    }

    @Test
    public void packagedRoutesConvertToCorridorsWithoutFabricatingCoordinates() throws IOException {
        SavedRouteSeed.Document document = SavedRouteSeed.load(assets());

        for (SavedRouteSeed.Route route : document.routes) {
            FetchedCorridor corridor = route.toFetchedCorridor(document.attribution);
            assertEquals(route.routeId, route.stops.size(), corridor.orderedStops.size());
            assertEquals(route.routeId, document.attribution, corridor.attribution);
            assertEquals(route.routeId, route.totalDistanceKm,
                    corridor.totalDistanceKm, 0.0);
            assertEquals(route.routeId, route.mapBaselineDurationSec.longValue(),
                    corridor.carBaselineDurationSec);
            assertTrue(route.routeId, corridor.polylinePoints.size() >= 2);

            SavedRouteSeed.Stop first = route.stops.get(0);
            SavedRouteSeed.Stop last = route.stops.get(route.stops.size() - 1);
            assertEquals(route.routeId, first.stopId, corridor.origin.placeId);
            assertEquals(route.routeId, first.name, corridor.origin.displayName);
            assertEquals(route.routeId, StopType.valueOf(first.stopType),
                    corridor.origin.stopType);
            assertEquals(route.routeId, last.stopId, corridor.destination.placeId);
            assertEquals(route.routeId, last.name, corridor.destination.displayName);
            assertEquals(route.routeId, StopType.valueOf(last.stopType),
                    corridor.destination.stopType);

            for (int i = 0; i < route.stops.size(); i++) {
                SavedRouteSeed.Stop seedStop = route.stops.get(i);
                CorridorStop stop = corridor.orderedStops.get(i);
                boolean expectedHasCoordinates =
                        seedStop.latitude != null && seedStop.longitude != null;
                assertEquals(route.routeId + "#" + i, seedStop.stopId, stop.stopId);
                assertEquals(route.routeId + "#" + i, seedStop.name, stop.stopName);
                assertEquals(route.routeId + "#" + i,
                        StopType.valueOf(seedStop.stopType), stop.stopType);
                assertEquals(route.routeId + "#" + i, i, stop.sequenceOrder);
                assertEquals(route.routeId + "#" + i,
                        seedStop.mapBaselineOffsetSec.longValue(),
                        stop.mapBaselineOffsetSec);
                assertEquals(route.routeId + "#" + i,
                        seedStop.distanceFromOriginKm,
                        stop.distanceFromOriginKm,
                        0.0);
                assertEquals(route.routeId + "#" + i,
                        expectedHasCoordinates, stop.hasCoordinates);
                if (expectedHasCoordinates) {
                    assertEquals(route.routeId + "#" + i,
                            seedStop.latitude, stop.latitude, 0.0);
                    assertEquals(route.routeId + "#" + i,
                            seedStop.longitude, stop.longitude, 0.0);
                } else {
                    assertEquals(route.routeId + "#" + i, 0.0, stop.latitude, 0.0);
                    assertEquals(route.routeId + "#" + i, 0.0, stop.longitude, 0.0);
                    assertEquals(route.routeId + "#" + i,
                            "unresolved", stop.coordinateStatus);
                    assertNull(route.routeId + "#" + i, stop.stopCode);
                }
            }
        }

        SavedRouteSeed.Route editableRoute = document.routes.get(9);
        assertEquals("aluva_kothamangalam", editableRoute.routeId);
        FetchedCorridor editable = editableRoute.toEditableCorridor(document.attribution);
        assertEquals(49, editable.orderedStops.size());
        int unresolvedCount = 0;
        for (CorridorStop stop : editable.orderedStops) {
            if (!stop.hasCoordinates) {
                unresolvedCount++;
                assertEquals("unresolved", stop.coordinateStatus);
                assertEquals(0.0, stop.latitude, 0.0);
                assertEquals(0.0, stop.longitude, 0.0);
            }
        }
        assertEquals(5, unresolvedCount);
        assertTrue(editable.orderedStops.get(0).hasCoordinates);
        assertTrue(editable.orderedStops.get(48).hasCoordinates);

        assertEquals("\u00a9 OpenStreetMap contributors",
                document.routes.get(0).toFetchedCorridor(null).attribution);
        assertEquals("\u00a9 OpenStreetMap contributors",
                editableRoute.toEditableCorridor(null).attribution);
    }

    private static void assertEndpointType(String routeId, SavedRouteSeed.Stop stop) {
        StopType type = StopType.valueOf(stop.stopType);
        assertTrue(routeId + " endpoint must be STAND or MAJOR_HUB",
                type == StopType.STAND || type == StopType.MAJOR_HUB);
        assertTrue(routeId + " endpoint isMain must be true", stop.isMain);
    }
}
