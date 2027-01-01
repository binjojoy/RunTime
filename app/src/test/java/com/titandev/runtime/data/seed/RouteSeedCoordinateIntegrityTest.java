package com.titandev.runtime.data.seed;

import androidx.annotation.NonNull;

import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.data.map.OverpassStop;
import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Host-side integrity checks for the bundled opt-in route catalogue. Unresolved stops must stay
 * explicitly unresolved with no usable coordinates or GPS match eligibility; approximate and
 * conflicting pins must retain their quality metadata.
 */
public class RouteSeedCoordinateIntegrityTest {

    private static final List<String> UNRESOLVED_NAMES_FORWARD = Arrays.asList(
            "Onnam Mile",
            "Vaidyasala",
            "Kuruppampady Hospital",
            "Millupady",
            "Thangalam");

    private static final List<String> UNRESOLVED_NAMES_REVERSE = Arrays.asList(
            "Thangalam",
            "Millupady",
            "Kuruppampady Hospital",
            "Vaidyasala",
            "Onnam Mile");

    private static final List<String> CONFLICT_NAMES = Arrays.asList(
            "Panikkaru Padi",
            "Government School Pady",
            "Vypin");

    @Test
    public void unresolvedStopsStayUnresolvedOrderedAndNeverGpsCandidates() throws IOException {
        SavedRouteSeed.Document document = loadAsset();
        assertEquals(11, document.routes.size());

        SavedRouteSeed.Route forward = route(document, "aluva_kothamangalam");
        SavedRouteSeed.Route reverse = route(document, "kothamangalam_aluva");
        assertEquals(UNRESOLVED_NAMES_FORWARD, forward.getUnresolvedStopNames());
        assertEquals(UNRESOLVED_NAMES_REVERSE, reverse.getUnresolvedStopNames());

        int unresolvedCount = 0;
        for (SavedRouteSeed.Route route : document.routes) {
            assertTrue(route.routeId, route.isSaveable());
            List<String> corridorNames = new ArrayList<>();
            FetchedCorridor corridor = route.toEditableCorridor(document.attribution);
            for (int i = 0; i < route.stops.size(); i++) {
                SavedRouteSeed.Stop stop = route.stops.get(i);
                corridorNames.add(stop.name);
                assertEquals(route.routeId + "#" + i, i, stop.sequenceOrder);
                if (stop.latitude == null || stop.longitude == null) {
                    unresolvedCount++;
                    assertNull(stop.latitude);
                    assertNull(stop.longitude);
                    assertEquals("coords_missing", stop.resolution);
                    assertEquals("unresolved", stop.coordinateStatus);
                    assertEquals(StopCoordinatePolicy.Quality.UNRESOLVED,
                            StopCoordinatePolicy.classify(
                                    false, 0.0, 0.0, stop.coordinateStatus));
                    assertFalse(StopCoordinatePolicy.hasPin(
                            false, 0.0, 0.0, stop.coordinateStatus));
                    assertFalse(StopCoordinatePolicy.isGpsMatchTarget(
                            false, 0.0, 0.0, stop.coordinateStatus));
                    assertEquals("unresolved", StopCoordinatePolicy.normalizeStatus(
                            false, 0.0, 0.0, "mapped_bus_stop"));
                    // Unresolved stops must be intermediate stops, never fabricated endpoints.
                    assertTrue(route.routeId + "#" + i, i > 0 && i < route.stops.size() - 1);

                    CorridorStop corridorStop = corridor.orderedStops.get(i);
                    assertFalse(corridorStop.hasCoordinates);
                    assertEquals("unresolved", corridorStop.coordinateStatus);
                    assertEquals(0.0, corridorStop.latitude, 0.0);
                    assertEquals(0.0, corridorStop.longitude, 0.0);
                    assertEquals(stop.name, corridorStop.stopName);
                } else {
                    assertEquals("resolved", stop.resolution);
                    assertTrue(GeoMath.isValidCoordinate(stop.latitude, stop.longitude));
                }
            }
            List<String> orderedNames = new ArrayList<>();
            for (SavedRouteSeed.Stop stop : route.stops) {
                orderedNames.add(stop.name);
            }
            assertEquals(route.routeId, corridorNames, orderedNames);
            for (int i = 0; i < route.stops.size(); i++) {
                assertEquals(route.routeId + "#" + i,
                        route.stops.get(i).name,
                        corridor.orderedStops.get(i).stopName);
            }
        }
        assertEquals(10, unresolvedCount);
    }

    @Test
    public void assetStatusCountsAndQualityArePreserved() throws IOException {
        SavedRouteSeed.Document document = loadAsset();
        Map<String, Integer> counts = new HashMap<>();
        int totalStops = 0;
        for (SavedRouteSeed.Route route : document.routes) {
            for (SavedRouteSeed.Stop stop : route.stops) {
                totalStops++;
                assertNotNull(route.routeId, stop.coordinateStatus);
                counts.merge(stop.coordinateStatus, 1, Integer::sum);
            }
        }
        assertEquals(430, totalStops);
        assertEquals(Integer.valueOf(240), counts.get("mapped_bus_stop"));
        assertEquals(Integer.valueOf(2), counts.get("mapped_bus_station"));
        assertEquals(Integer.valueOf(77), counts.get("multiple_platform_candidate"));
        assertEquals(Integer.valueOf(59), counts.get("gtfs_map_anchor"));
        assertEquals(Integer.valueOf(15), counts.get("approximate_anchor"));
        assertEquals(Integer.valueOf(14), counts.get("approximate_poi_anchor"));
        assertEquals(Integer.valueOf(2), counts.get("approximate_locality_anchor"));
        assertEquals(Integer.valueOf(8), counts.get("candidate_match"));
        assertEquals(Integer.valueOf(3), counts.get("route_geometry_conflict"));
        assertEquals(Integer.valueOf(10), counts.get("unresolved"));

        for (SavedRouteSeed.Route route : document.routes) {
            FetchedCorridor corridor = route.toFetchedCorridor(document.attribution);
            for (int i = 0; i < route.stops.size(); i++) {
                SavedRouteSeed.Stop stop = route.stops.get(i);
                CorridorStop corridorStop = corridor.orderedStops.get(i);
                assertEquals(route.routeId + "#" + i,
                        stop.coordinateStatus, corridorStop.coordinateStatus);
                if (stop.coordinateStatus.startsWith("approximate_")
                        || "gtfs_map_anchor".equals(stop.coordinateStatus)
                        || "candidate_match".equals(stop.coordinateStatus)
                        || "multiple_platform_candidate".equals(stop.coordinateStatus)) {
                    StopCoordinatePolicy.Quality quality = StopCoordinatePolicy.classify(
                            corridorStop.hasCoordinates,
                            corridorStop.latitude,
                            corridorStop.longitude,
                            corridorStop.coordinateStatus);
                    assertEquals(route.routeId + "#" + i,
                            StopCoordinatePolicy.Quality.APPROXIMATE, quality);
                    assertTrue(StopCoordinatePolicy.isGpsMatchTarget(
                            corridorStop.hasCoordinates,
                            corridorStop.latitude,
                            corridorStop.longitude,
                            corridorStop.coordinateStatus));
                    assertFalse(StopCoordinatePolicy.isSurveyGrade(
                            corridorStop.hasCoordinates,
                            corridorStop.latitude,
                            corridorStop.longitude,
                            corridorStop.coordinateStatus));
                    assertEquals(150.0, StopCoordinatePolicy.matchRadiusMeters(
                            quality, 80.0), 0.0);
                }
            }
        }
    }

    @Test
    public void conflictingPinsRetainMetadataButAreExcludedFromMatching() throws IOException {
        SavedRouteSeed.Document document = loadAsset();
        SavedRouteSeed.Route conflicted = route(document, "cherai_highcourt_via_vypin");
        List<String> conflictNames = new ArrayList<>();
        List<Integer> conflictIndices = new ArrayList<>();
        for (int i = 0; i < conflicted.stops.size(); i++) {
            SavedRouteSeed.Stop stop = conflicted.stops.get(i);
            if ("route_geometry_conflict".equals(stop.coordinateStatus)) {
                conflictNames.add(stop.name);
                conflictIndices.add(i);
            }
        }
        assertEquals(CONFLICT_NAMES, conflictNames);
        assertEquals(3, conflictIndices.size());

        FetchedCorridor corridor = conflicted.toFetchedCorridor(document.attribution);
        List<BoardingVerifier.StopInput> inputs = new ArrayList<>();
        for (int i = 0; i < corridor.orderedStops.size(); i++) {
            CorridorStop stop = corridor.orderedStops.get(i);
            inputs.add(new BoardingVerifier.StopInput(
                    stop.stopId,
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.distanceFromOriginKm,
                    stop.coordinateStatus));
            if ("route_geometry_conflict".equals(stop.coordinateStatus)) {
                assertTrue("conflicting pin is retained for display", stop.hasCoordinates);
                assertTrue(GeoMath.isValidCoordinate(stop.latitude, stop.longitude));
                assertEquals(StopCoordinatePolicy.Quality.CONFLICT,
                        StopCoordinatePolicy.classify(
                                stop.hasCoordinates,
                                stop.latitude,
                                stop.longitude,
                                stop.coordinateStatus));
                assertFalse(StopCoordinatePolicy.isUsableAnchor(
                        stop.hasCoordinates,
                        stop.latitude,
                        stop.longitude,
                        stop.coordinateStatus));
                assertFalse(StopCoordinatePolicy.isGpsMatchTarget(
                        stop.hasCoordinates,
                        stop.latitude,
                        stop.longitude,
                        stop.coordinateStatus));
                assertEquals(0.0, StopCoordinatePolicy.matchRadiusMeters(
                        StopCoordinatePolicy.Quality.CONFLICT, 80.0), 0.0);
            }
        }

        List<LatLngPoint> polyline = PolylineCodec.decode(conflicted.routePolylineEncoded);
        BoardingVerifier.RouteGeometry geometry =
                BoardingVerifier.RouteGeometry.of(polyline, inputs);
        assertEquals(conflicted.stops.size() - conflictIndices.size(),
                geometry.mappedNodes.size());
        for (Integer conflictIndex : conflictIndices) {
            assertFalse(geometry.mappedRouteIndices.contains(conflictIndex));
        }
        assertEquals(conflicted.stops.size(), geometry.stopCount());
    }

    @Test
    public void noRouteUsesRouteGeometryConflictAsAnEndpoint() throws IOException {
        SavedRouteSeed.Document document = loadAsset();
        for (SavedRouteSeed.Route route : document.routes) {
            SavedRouteSeed.Stop first = route.stops.get(0);
            SavedRouteSeed.Stop last = route.stops.get(route.stops.size() - 1);
            for (SavedRouteSeed.Stop endpoint : Arrays.asList(first, last)) {
                assertTrue(route.routeId, endpoint.latitude != null && endpoint.longitude != null);
                StopCoordinatePolicy.Quality quality = StopCoordinatePolicy.classify(
                        true, endpoint.latitude, endpoint.longitude, endpoint.coordinateStatus);
                assertTrue(route.routeId + " endpoint " + endpoint.name,
                        quality == StopCoordinatePolicy.Quality.MAPPED
                                || quality == StopCoordinatePolicy.Quality.APPROXIMATE);
                assertFalse(route.routeId + " endpoint " + endpoint.name,
                        StopCoordinatePolicy.isConflictStatus(endpoint.coordinateStatus));
            }
        }
    }

    private static SavedRouteSeed.Document loadAsset() throws IOException {
        Path path = repoRoot().resolve("app/src/main/assets/saved_routes.json");
        assertTrue("Missing asset: " + path, Files.isRegularFile(path));
        String json = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        SavedRouteSeed.Document document = SavedRouteSeed.parse(json);
        assertNotNull(document);
        return document;
    }

    private static SavedRouteSeed.Route route(
            @NonNull SavedRouteSeed.Document document, @NonNull String routeId) {
        for (SavedRouteSeed.Route route : document.routes) {
            if (routeId.equals(route.routeId)) {
                return route;
            }
        }
        throw new AssertionError("Missing route " + routeId);
    }

    private static Path repoRoot() {
        Path cwd = Paths.get(System.getProperty("user.dir"));
        Path[] candidates = {
                cwd,
                cwd.getParent(),
                cwd.getParent() == null ? null : cwd.getParent().getParent()
        };
        for (Path candidate : candidates) {
            if (candidate != null
                    && Files.isRegularFile(candidate.resolve(
                    "app/src/main/res/values/strings.xml"))) {
                return candidate;
            }
        }
        return cwd;
    }
}
