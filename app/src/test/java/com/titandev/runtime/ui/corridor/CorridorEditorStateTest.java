package com.titandev.runtime.ui.corridor;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for the Add/Edit Route retained draft model: configuration-change state lives
 * in the ViewModel, while process recreation serializes only compact draft fields. Corridor
 * polyline geometry is never stored in the saved-state JSON.
 */
public class CorridorEditorStateTest {

    @Test
    public void addDraftRoundTripPreservesEditsBusAndErrorsWithoutGeometry() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");
        CorridorStop first = stop("stop-1", "First Stop", "FST", StopType.STAND,
                10.12, 76.22, 0, 0.0, 0, "osm");
        CorridorStop edited = stop("stop-2", "Edited Manual Stop", null,
                StopType.PASSING_STOP, 10.30, 76.40, 1, 12.4, 900, "manual");
        CorridorStop reordered = stop("stop-3", "Destination Hub", "DST",
                StopType.MAJOR_HUB, 10.50, 76.60, 2, 25.0, 1800, "osm");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(true);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.originQuery = "Origin query text";
        state.destinationQuery = "Destination query text";
        state.catalogueSearchQuery = "saved search";
        state.catalogueOpen = true;
        state.selectedCatalogueRouteId = "catalogue-1";
        state.stops = new ArrayList<>(Arrays.asList(reordered, first, edited));
        state.pendingBus = new BusEntity(
                "Route Express",
                "REG-42",
                Operator.PRIVATE,
                ServiceClass.FP,
                15 * 60 + 40,
                "Skips minor stops");
        state.applyFetchedCorridor(corridor(origin, destination, hugeGeometryToken()),
                CorridorEditorState.CorridorSource.ONLINE_FETCH);
        state.pendingDegradedSave = true;
        state.savedWithDegradedGeometry = true;
        state.lastFailureWasOffline = true;
        state.lastMapFailureStatus = "TIMEOUT";
        state.lastFetchNoRoute = true;
        state.lastFetchNoStops = true;
        state.retryAction = CorridorEditorState.RetryAction.FETCH;
        state.saveFailed = true;
        state.saveFailedConflict = true;
        state.saveFailedInUse = true;
        state.saveErrorMessage = "Local save failed";

        String json = state.toSavedDraftJson();

        assertFalse("Polyline encoding must stay out of saved state",
                json.contains(hugeGeometryToken()));
        assertFalse(json.contains("polylineEncoded"));
        assertFalse(json.contains("polylinePoints"));
        assertFalse(json.contains("orderedStops"));
        assertFalse(json.contains("attribution"));
        assertTrue("Compact draft JSON must remain small", json.length() < 6000);

        CorridorEditorState restored = CorridorEditorState.fromSavedDraftJson(json);
        assertNotNull(restored);
        assertTrue(restored.initialized);
        assertFalse(restored.isEditMode);
        assertFalse(restored.isUnsavedEditDraft);
        assertNull(restored.editRouteId);
        assertEquals(state.draftRouteId, restored.draftRouteId);
        assertEquals(origin.placeId, restored.selectedOrigin.placeId);
        assertEquals(destination.placeId, restored.selectedDestination.placeId);
        assertEquals("Origin query text", restored.originQuery);
        assertEquals("Destination query text", restored.destinationQuery);
        assertEquals("saved search", restored.catalogueSearchQuery);
        assertTrue(restored.catalogueOpen);
        assertEquals("catalogue-1", restored.selectedCatalogueRouteId);
        assertEquals(3, restored.stops.size());
        assertEquals("stop-3", restored.stops.get(0).stopId);
        assertEquals("stop-1", restored.stops.get(1).stopId);
        assertEquals("Edited Manual Stop", restored.stops.get(2).stopName);
        assertNull(restored.stops.get(2).stopCode);
        assertEquals(StopType.PASSING_STOP, restored.stops.get(2).stopType);
        assertEquals(12.4, restored.stops.get(2).distanceFromOriginKm, 0.0001);
        assertEquals(900L, restored.stops.get(2).mapBaselineOffsetSec);
        assertNotNull(restored.pendingBus);
        assertEquals("Route Express", restored.pendingBus.displayName);
        assertEquals("REG-42", restored.pendingBus.fleetOrRegNumber);
        assertEquals(Operator.PRIVATE, restored.pendingBus.operator);
        assertEquals(ServiceClass.FP, restored.pendingBus.serviceClass);
        assertEquals(Integer.valueOf(15 * 60 + 40),
                restored.pendingBus.usualDepartureMinuteOfDay);
        assertEquals("Skips minor stops", restored.pendingBus.notes);

        assertNull("Geometry is not serialized into the Bundle", restored.fetchedCorridor);
        assertTrue(restored.hasFetchedCorridor);
        assertTrue(restored.geometryNeedsRefresh);
        assertTrue(restored.needsRecoveryNotice());
        assertTrue(restored.pendingDegradedSave);
        assertTrue(restored.savedWithDegradedGeometry);
        assertTrue(restored.lastFailureWasOffline);
        assertEquals("TIMEOUT", restored.lastMapFailureStatus);
        assertTrue(restored.lastFetchNoRoute);
        assertTrue(restored.lastFetchNoStops);
        assertEquals(CorridorEditorState.RetryAction.FETCH, restored.retryAction);
        assertTrue(restored.saveFailed);
        assertTrue(restored.saveFailedConflict);
        assertTrue(restored.saveFailedInUse);
        assertEquals("Local save failed", restored.saveErrorMessage);
        assertTrue("Restored drafts must reconcile against Room before another save",
                restored.checkingCommittedSave);
        assertFalse(restored.saveSucceeded);
        assertTrue(restored.matchesCorridorEndpoints(origin, destination));
        assertFalse("Changed endpoints must not reuse stops from the old corridor",
                restored.matchesCorridorEndpoints(origin,
                        place("new-dest", "Other", "Other", 11.0, 77.0,
                                StopType.PASSING_STOP, null)));
    }

    @Test
    public void catalogueDraftCanRebuildGeometryOfflineWithoutOnlineRefresh() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(false);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.originQuery = "Origin";
        state.destinationQuery = "Destination";
        state.selectedCatalogueRouteId = "catalogue-route-1";
        state.stops = new ArrayList<>(Arrays.asList(
                stop("stop-1", "Edited Name", "EDIT", StopType.STAND,
                        10.12, 76.22, 0, 0.0, 0, "manual"),
                stop("stop-2", "Destination Hub", "DST", StopType.MAJOR_HUB,
                        10.50, 76.60, 1, 25.0, 1800, "seed")));
        state.applyFetchedCorridor(corridor(origin, destination, hugeGeometryToken()),
                CorridorEditorState.CorridorSource.CATALOGUE);

        CorridorEditorState restored =
                CorridorEditorState.fromSavedDraftJson(state.toSavedDraftJson());

        assertNotNull(restored);
        assertNull(restored.fetchedCorridor);
        assertTrue(restored.hasFetchedCorridor);
        assertTrue(restored.pendingCatalogueGeometryRestore);
        assertFalse(restored.geometryNeedsRefresh);
        assertFalse(restored.needsRecoveryNotice());
        assertEquals(CorridorEditorState.CorridorSource.CATALOGUE, restored.corridorSource);
        assertEquals("catalogue-route-1", restored.selectedCatalogueRouteId);
        assertEquals(2, restored.stops.size());
        assertEquals("Edited Name", restored.stops.get(0).stopName);
        assertEquals("EDIT", restored.stops.get(0).stopCode);
        assertFalse(restored.needsRecoveryNotice());
    }

    @Test
    public void interruptedFetchAfterProcessDeathPreservesStopsAndRequestsRetry() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(false);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.stops = new ArrayList<>(Arrays.asList(
                stop("stop-1", "First", null, StopType.PASSING_STOP,
                        10.12, 76.22, 0, 0.0, 0, "osm"),
                stop("stop-2", "Second", null, StopType.PASSING_STOP,
                        10.20, 76.30, 1, 10.0, 600, "osm")));
        state.applyFetchedCorridor(corridor(origin, destination, hugeGeometryToken()),
                CorridorEditorState.CorridorSource.ONLINE_FETCH);
        state.isFetching = true;
        state.retryAction = CorridorEditorState.RetryAction.NONE;
        state.fetchGeneration = 7;

        CorridorEditorState restored =
                CorridorEditorState.fromSavedDraftJson(state.toSavedDraftJson());

        assertNotNull(restored);
        assertFalse(restored.isFetching);
        assertTrue(restored.fetchInterrupted);
        assertTrue(restored.geometryNeedsRefresh);
        assertTrue(restored.needsRecoveryNotice());
        assertEquals(CorridorEditorState.RetryAction.FETCH, restored.retryAction);
        assertNull(restored.fetchedCorridor);
        assertEquals(2, restored.stops.size());
        assertEquals("First", restored.stops.get(0).stopName);
        assertEquals("Second", restored.stops.get(1).stopName);
        assertTrue(restored.matchesCorridorEndpoints(origin, destination));
        assertTrue(restored.checkingCommittedSave);
    }

    @Test
    public void interruptedSaveRequiresCommittedCheckAndKeepsStableRouteId() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(false);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.stops = new ArrayList<>(Arrays.asList(
                stop("stop-1", "First", null, StopType.PASSING_STOP,
                        10.12, 76.22, 0, 0.0, 0, "osm"),
                stop("stop-2", "Second", null, StopType.PASSING_STOP,
                        10.20, 76.30, 1, 10.0, 600, "osm")));
        state.isSaving = true;
        state.saveRecoveryPending = false;
        String stableId = state.draftRouteId;

        CorridorEditorState restored =
                CorridorEditorState.fromSavedDraftJson(state.toSavedDraftJson());

        assertNotNull(restored);
        assertFalse(restored.isSaving);
        assertFalse(restored.saveSucceeded);
        assertTrue(restored.saveRecoveryPending);
        assertTrue(restored.checkingCommittedSave);
        assertEquals(stableId, restored.draftRouteId);
        assertEquals(CorridorEditorState.RetryAction.FETCH, restored.retryAction);

        CorridorEditorState secondRestore =
                CorridorEditorState.fromSavedDraftJson(restored.toSavedDraftJson());
        assertNotNull(secondRestore);
        assertEquals(stableId, secondRestore.draftRouteId);
        assertTrue(secondRestore.saveRecoveryPending);
        assertTrue(secondRestore.checkingCommittedSave);
    }

    @Test
    public void unsavedCatalogueEditDraftRestoresEditIdentityButDurableEditIsNotADraft() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");

        CorridorEditorState unsavedEdit = new CorridorEditorState();
        unsavedEdit.initAddDraft(false);
        unsavedEdit.selectedOrigin = origin;
        unsavedEdit.selectedDestination = destination;
        unsavedEdit.applyFetchedCorridor(corridor(origin, destination, hugeGeometryToken()),
                CorridorEditorState.CorridorSource.CATALOGUE);
        unsavedEdit.selectedCatalogueRouteId = "catalogue-edit-1";
        unsavedEdit.isEditMode = true;
        unsavedEdit.isUnsavedEditDraft = true;
        unsavedEdit.editRouteId = "catalogue-edit-1";
        unsavedEdit.draftRouteId = "catalogue-edit-1";

        CorridorEditorState restored = CorridorEditorState.fromSavedDraftJson(
                unsavedEdit.toSavedDraftJson());
        assertNotNull(restored);
        assertTrue(restored.isEditMode);
        assertTrue(restored.isUnsavedEditDraft);
        assertEquals("catalogue-edit-1", restored.editRouteId);
        assertEquals("catalogue-edit-1", restored.draftRouteId);
        assertEquals("catalogue-edit-1", restored.selectedCatalogueRouteId);
        assertTrue(restored.pendingCatalogueGeometryRestore);
        assertTrue(restored.checkingCommittedSave);

        CorridorEditorState durableEdit = new CorridorEditorState();
        durableEdit.initEditRoute("saved-route-1");
        String durableJson = durableEdit.toSavedDraftJson();
        assertFalse("Durable edit ids are never written into a draft payload",
                durableJson.contains("saved-route-1"));
        CorridorEditorState accidentallyRestored =
                CorridorEditorState.fromSavedDraftJson(durableJson);
        assertNotNull(accidentallyRestored);
        assertFalse(accidentallyRestored.isEditMode);
        assertFalse(accidentallyRestored.isUnsavedEditDraft);
        assertNull(accidentallyRestored.editRouteId);
        assertFalse(accidentallyRestored.checkingCommittedSave);
    }

    @Test
    public void endpointSelectionBeforeFetchRoundTripsTextAndChoicesWithoutGeometry() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(false);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.originQuery = "Origin Stand";
        state.destinationQuery = "Destination Hub";
        state.autocompleteVisible = true;
        state.autocompleteForOrigin = false;
        state.autocompleteStatus = "Matches";

        String json = state.toSavedDraftJson();
        CorridorEditorState restored = CorridorEditorState.fromSavedDraftJson(json);

        assertNotNull(restored);
        assertEquals(origin.placeId, restored.selectedOrigin.placeId);
        assertEquals(destination.placeId, restored.selectedDestination.placeId);
        assertEquals("Origin Stand", restored.originQuery);
        assertEquals("Destination Hub", restored.destinationQuery);
        assertFalse(restored.hasFetchedCorridor);
        assertFalse(restored.geometryNeedsRefresh);
        assertFalse(restored.needsRecoveryNotice());
        assertNull(restored.fetchedCorridor);
        assertTrue(restored.stops.isEmpty());
        assertTrue(restored.checkingCommittedSave);
        assertFalse("Transient autocomplete UI is rebuilt, not bundled",
                json.contains("autocompleteStatus") || json.contains("\"Matches\""));
        assertEquals(state.draftRouteId, restored.draftRouteId);
    }

    @Test
    public void failedRequestAndOfflineFlagsRoundTripForManualRetry() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(false);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.originQuery = "Origin";
        state.destinationQuery = "Destination";
        state.lastFailureWasOffline = true;
        state.lastMapFailureStatus = "NETWORK_OFFLINE";
        state.retryAction = CorridorEditorState.RetryAction.FETCH;
        state.lastFetchNoRoute = false;
        state.lastFetchNoStops = false;

        CorridorEditorState restored =
                CorridorEditorState.fromSavedDraftJson(state.toSavedDraftJson());

        assertNotNull(restored);
        assertTrue(restored.lastFailureWasOffline);
        assertEquals("NETWORK_OFFLINE", restored.lastMapFailureStatus);
        assertEquals(CorridorEditorState.RetryAction.FETCH, restored.retryAction);
        assertEquals(origin.placeId, restored.selectedOrigin.placeId);
        assertEquals(destination.placeId, restored.selectedDestination.placeId);
        assertFalse(restored.hasFetchedCorridor);

        CorridorEditorState failed = new CorridorEditorState();
        failed.initAddDraft(false);
        failed.selectedOrigin = origin;
        failed.selectedDestination = destination;
        failed.lastFailureWasOffline = false;
        failed.lastMapFailureStatus = "SERVER_ERROR";
        failed.retryAction = CorridorEditorState.RetryAction.FETCH;
        CorridorEditorState failedRestored =
                CorridorEditorState.fromSavedDraftJson(failed.toSavedDraftJson());
        assertNotNull(failedRestored);
        assertFalse(failedRestored.lastFailureWasOffline);
        assertEquals("SERVER_ERROR", failedRestored.lastMapFailureStatus);
        assertEquals(CorridorEditorState.RetryAction.FETCH, failedRestored.retryAction);
    }

    @Test
    public void pendingBusDraftRoutesRoundTripAndStayDeduplicated() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(false);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.pendingBus = new BusEntity(
                "Route Express", "REG-42", Operator.PRIVATE, ServiceClass.FP,
                15 * 60 + 40, "Skips minor stops");
        state.pendingBusRouteIds = new ArrayList<>(Arrays.asList("route-1", "route-2"));

        String json = state.toSavedDraftJson();
        CorridorEditorState restored = CorridorEditorState.fromSavedDraftJson(json);

        assertNotNull(restored);
        assertNotNull(restored.pendingBus);
        assertEquals("Route Express", restored.pendingBus.displayName);
        assertEquals(Arrays.asList("route-1", "route-2"), restored.pendingBusRouteIds);
        assertTrue(restored.pendingBusRouteIds.contains("route-1"));
        assertTrue(restored.pendingBusRouteIds.contains("route-2"));
    }

    @Test
    public void appliedRecoveredGeometryKeepsUserEditedStopsAndUpdatesCorridorEndpoints() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");
        CorridorStop manual = stop("manual-1", "Manual Stop", null,
                StopType.PASSING_STOP, 10.25, 76.35, 0, 4.2, 300, "manual");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(false);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.setStops(Arrays.asList(manual));
        state.geometryNeedsRefresh = true;
        state.fetchInterrupted = true;
        state.retryAction = CorridorEditorState.RetryAction.FETCH;

        FetchedCorridor geometry = corridor(origin, destination, hugeGeometryToken());
        state.applyRecoveredGeometry(geometry);

        assertNotNull(state.fetchedCorridor);
        assertTrue(state.hasFetchedCorridor);
        assertFalse(state.geometryNeedsRefresh);
        assertFalse(state.fetchInterrupted);
        assertEquals(1, state.stops.size());
        assertEquals("Manual Stop", state.stops.get(0).stopName);
        assertNull(state.stops.get(0).stopCode);
        assertTrue(state.matchesCorridorEndpoints(origin, destination));
        assertEquals(origin.placeId, state.selectedOrigin.placeId);
        assertEquals(destination.placeId, state.selectedDestination.placeId);
    }

    @Test
    public void saveSucceededIsReconciledAgainstRoomAfterRestoreNotSerialized() {
        PlaceCandidate origin = place("origin-id", "Origin Stand", "Origin", 10.10, 76.20,
                StopType.STAND, "ORG");
        PlaceCandidate destination = place("dest-id", "Destination Hub", "Destination",
                10.50, 76.60, StopType.MAJOR_HUB, "DST");

        CorridorEditorState state = new CorridorEditorState();
        state.initAddDraft(false);
        state.selectedOrigin = origin;
        state.selectedDestination = destination;
        state.stops = new ArrayList<>(Arrays.asList(
                stop("stop-1", "First", null, StopType.PASSING_STOP,
                        10.12, 76.22, 0, 0.0, 0, "osm"),
                stop("stop-2", "Second", null, StopType.PASSING_STOP,
                        10.20, 76.30, 1, 10.0, 600, "osm")));
        state.saveSucceeded = true;
        state.saveSuccessLabel = "Origin \u2192 Destination";
        state.saveSuccessStopCount = 2;
        state.checkingCommittedSave = false;

        String json = state.toSavedDraftJson();
        CorridorEditorState restored = CorridorEditorState.fromSavedDraftJson(json);

        assertNotNull(restored);
        assertFalse("Success must be re-verified against Room, never assumed from Bundle",
                restored.saveSucceeded);
        assertNull(restored.saveSuccessLabel);
        assertTrue(restored.checkingCommittedSave);
        assertEquals(state.draftRouteId, restored.draftRouteId);
        assertFalse(json.contains("saveSucceeded"));
    }

    @Test
    public void draftJsonIsStrictAboutMalformedOrUnknownPayloads() {
        assertNull(CorridorEditorState.fromSavedDraftJson(null));
        assertNull(CorridorEditorState.fromSavedDraftJson(""));
        assertNull(CorridorEditorState.fromSavedDraftJson("not-json"));
        assertNull(CorridorEditorState.fromSavedDraftJson("{\"version\":999}"));
    }

    private static String hugeGeometryToken() {
        StringBuilder builder = new StringBuilder("ENCODED_GEOMETRY_TOKEN_");
        for (int i = 0; i < 400; i++) {
            builder.append("_POINT");
        }
        return builder.toString();
    }

    private static FetchedCorridor corridor(PlaceCandidate origin,
                                            PlaceCandidate destination,
                                            String encoded) {
        List<LatLngPoint> points = new ArrayList<>();
        for (int i = 0; i < 450; i++) {
            points.add(new LatLngPoint(
                    origin.latitude + (destination.latitude - origin.latitude) * (i / 449.0),
                    origin.longitude + (destination.longitude - origin.longitude) * (i / 449.0)));
        }
        List<CorridorStop> stops = new ArrayList<>(Arrays.asList(
                stop(origin.placeId, origin.shortName, origin.suggestedStopCode,
                        origin.stopType, origin.latitude, origin.longitude, 0, 0.0, 0, "osm"),
                stop(destination.placeId, destination.shortName,
                        destination.suggestedStopCode, destination.stopType,
                        destination.latitude, destination.longitude, 1, 25.0, 1800, "osm")));
        return new FetchedCorridor(
                origin,
                destination,
                encoded,
                points,
                25.0,
                1800L,
                stops,
                "Map attribution that must not be serialized in the draft");
    }

    private static PlaceCandidate place(String id,
                                        String displayName,
                                        String shortName,
                                        double lat,
                                        double lng,
                                        StopType type,
                                        String code) {
        return new PlaceCandidate(id, displayName, shortName, lat, lng, type, code);
    }

    private static CorridorStop stop(String id,
                                     String name,
                                     String code,
                                     StopType type,
                                     double lat,
                                     double lng,
                                     int order,
                                     double distanceKm,
                                     long baselineSec,
                                     String source) {
        return new CorridorStop(
                id,
                name,
                code,
                type,
                type != StopType.PASSING_STOP,
                lat,
                lng,
                order,
                distanceKm,
                baselineSec,
                source);
    }
}
