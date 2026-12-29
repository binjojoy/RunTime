package com.titandev.runtime.ui.search;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Pure-JVM tests for UI-05 Search selection, validation, recent-search persistence,
 * suggestion composition and local saved-bus lookup.
 */
public class SearchFlowTest {

    @Test
    public void localIndexUsesOnlyMappedSavedAndCatalogueStops() {
        StopEntity mappedSaved = stop(
                "s1", "Saved Alpha", "ALP", StopType.STAND, 10.1, 76.1, true);
        StopEntity unmappedSaved = stop(
                "s2", "Unmapped Beta", "BET", StopType.MAJOR_HUB, 0.0, 0.0, false);
        StopEntity passing = stop(
                "s3", "Passing Gamma", "IGNORED", StopType.PASSING_STOP, 10.2, 76.2, true);

        SavedRouteSeed.Stop catalogueMapped = catalogueStop(
                "c1", "Catalogue Delta", "10.3", "76.3", "MAJOR_HUB");
        SavedRouteSeed.Stop catalogueUnmapped = catalogueStop(
                "c2", "Catalogue Missing", null, null, "STAND");
        SavedRouteSeed.Document document = documentWithStops(
                Arrays.asList(catalogueMapped, catalogueUnmapped, catalogueMapped));

        SearchLocalIndex index = new SearchLocalIndex(
                Arrays.asList(mappedSaved, unmappedSaved, passing), document);

        List<String> labels = new ArrayList<>();
        for (SearchEndpoint endpoint : index.all()) {
            labels.add(endpoint.label);
        }
        assertTrue(labels.contains("Saved Alpha"));
        assertTrue(labels.contains("Passing Gamma"));
        assertTrue(labels.contains("Catalogue Delta"));
        assertFalse(labels.contains("Unmapped Beta"));
        assertFalse(labels.contains("Catalogue Missing"));

        SearchEndpoint passingEndpoint = index.search("gamma").get(0);
        assertNull("Passing stops must keep stopCode null", passingEndpoint.stopCode);
        assertEquals(StopType.PASSING_STOP, passingEndpoint.stopType);
        assertTrue(passingEndpoint.hasCoordinates);

        SearchEndpoint savedEndpoint = index.search("ALP").get(0);
        assertEquals("Saved Alpha", savedEndpoint.label);
        assertEquals("ALP", savedEndpoint.stopCode);
        assertEquals(SearchEndpoint.Origin.SAVED_STOP, savedEndpoint.origin);
        assertEquals(10.1, savedEndpoint.latitude, 0.0);
        assertEquals(76.1, savedEndpoint.longitude, 0.0);
        assertEquals(1, index.search("catalogue delta").size());
    }

    @Test
    public void catalogueStopWithoutCoordinatesIsUnresolvedAndNeverSelectable() {
        SavedRouteSeed.Stop missing = catalogueStop(
                "c1", "No Coordinates", null, null, "PASSING_STOP");
        SearchEndpoint endpoint = SearchEndpoint.fromCatalogueStop(missing);
        assertFalse(endpoint.hasCoordinates);
        assertFalse(endpoint.isValid());
        assertEquals(0.0, endpoint.latitude, 0.0);
        assertEquals(0.0, endpoint.longitude, 0.0);

        SavedRouteSeed.Document document = documentWithStops(
                Collections.singletonList(missing));
        SearchLocalIndex index = new SearchLocalIndex(null, document);
        assertTrue(index.all().isEmpty());
        assertTrue(index.search("No Coordinates").isEmpty());
    }

    @Test
    public void selectionKeepsRealEndpointObjectsAndSwapExchangesThem() {
        SearchEndpoint alpha = SearchEndpoint.fromStop(stop(
                "s1", "Alpha Stand", "ALP", StopType.STAND, 10.1, 76.1, true));
        SearchEndpoint beta = SearchEndpoint.fromPlaceCandidate(new PlaceCandidate(
                "osm:node:42", "Beta Junction, Road", "Beta Junction",
                10.2, 76.2, StopType.MAJOR_HUB, "BET"));

        SearchFormState state = new SearchFormState();
        state.selectSource(alpha);
        state.selectDestination(beta);
        assertSame(alpha, state.getSourceEndpoint());
        assertSame(beta, state.getDestinationEndpoint());
        assertEquals("Alpha Stand", state.getSourceText());
        assertEquals("Beta Junction", state.getDestinationText());
        assertTrue(state.validate().isValid());

        state.swap();
        assertSame(beta, state.getSourceEndpoint());
        assertSame(alpha, state.getDestinationEndpoint());
        assertEquals("Beta Junction", state.getSourceText());
        assertEquals("Alpha Stand", state.getDestinationText());
        assertEquals(10.2, state.getSourceEndpoint().latitude, 0.0);
        assertTrue(state.validate().isValid());

        // Editing typed text always discards the old endpoint object; no coordinate is ever
        // inferred from the typed label.
        state.editSourceText("Alpha Stand");
        assertNull(state.getSourceEndpoint());
        assertEquals(SearchFormState.ValidationCode.SOURCE_UNRESOLVED,
                state.validate(1, 1).code);
    }

    @Test
    public void validationCoversBlankAmbiguousUnresolvedAndSameEndpoint() {
        SearchEndpoint alpha = SearchEndpoint.fromStop(stop(
                "s1", "Alpha Stand", "ALP", StopType.STAND, 10.1, 76.1, true));
        SearchEndpoint beta = SearchEndpoint.fromStop(stop(
                "s2", "Beta Stop", null, StopType.PASSING_STOP, 10.2, 76.2, true));

        SearchFormState state = new SearchFormState();
        assertEquals(SearchFormState.ValidationCode.BOTH_BLANK, state.validate().code);
        assertEquals(SearchFormState.Field.BOTH, state.validate().field);

        state.editDestinationText("Beta");
        assertEquals(SearchFormState.ValidationCode.SOURCE_BLANK, state.validate().code);

        state.editSourceText("Alpha");
        assertEquals(SearchFormState.ValidationCode.SOURCE_AMBIGUOUS,
                state.validate(2, 1).code);
        assertEquals(SearchFormState.ValidationCode.SOURCE_UNRESOLVED,
                state.validate(1, 1).code);

        state.selectSource(alpha);
        assertEquals(SearchFormState.ValidationCode.DEST_UNRESOLVED,
                state.validate(1, 1).code);
        assertEquals(SearchFormState.ValidationCode.DEST_AMBIGUOUS,
                state.validate(1, 3).code);

        state.selectDestination(alpha);
        assertEquals(SearchFormState.ValidationCode.SAME_ENDPOINT, state.validate().code);

        state.selectDestination(beta);
        assertTrue(state.validate().isValid());

        state.clearSource();
        assertEquals(SearchFormState.ValidationCode.SOURCE_BLANK, state.validate().code);
        state.clearDestination();
        assertEquals(SearchFormState.ValidationCode.BOTH_BLANK, state.validate().code);
    }

    @Test
    public void recentHistoryIsBoundedNewestFirstAndDeDuplicated() {
        List<RecentSearch> history = Collections.emptyList();
        for (int i = 0; i < 7; i++) {
            RecentSearch item = new RecentSearch(
                    endpoint("Source " + i, 10.0 + i, 76.0 + i),
                    endpoint("Destination " + i, 11.0 + i, 77.0 + i));
            history = SearchRecentHistory.add(history, item);
        }
        assertEquals(SearchRecentHistory.MAX_ITEMS, history.size());
        assertEquals("Source 6 \u2192 Destination 6", history.get(0).label());
        assertEquals("Source 2 \u2192 Destination 2", history.get(4).label());

        List<RecentSearch> existing = Arrays.asList(
                new RecentSearch(endpoint("A", 1.0, 1.0), endpoint("B", 2.0, 2.0)),
                new RecentSearch(endpoint("C", 3.0, 3.0), endpoint("D", 4.0, 4.0)));
        RecentSearch duplicate = new RecentSearch(
                endpoint("C", 3.0, 3.0), endpoint("D", 4.0, 4.0));
        List<RecentSearch> updated = SearchRecentHistory.add(existing, duplicate);
        assertEquals(2, updated.size());
        assertEquals("C \u2192 D", updated.get(0).label());
        assertEquals("A \u2192 B", updated.get(1).label());
    }

    @Test
    public void recentHistorySanitizerDropsInvalidAndSameEndpoints() {
        SearchEndpoint validA = endpoint("A", 10.0, 76.0);
        SearchEndpoint validB = endpoint("B", 10.1, 76.1);
        SearchEndpoint unmapped = new SearchEndpoint(
                "bad", "Unmapped", "", null, 0.0, 0.0, false,
                StopType.PASSING_STOP, SearchEndpoint.Origin.SAVED_STOP);
        List<RecentSearch> sanitized = SearchRecentHistory.sanitize(Arrays.asList(
                new RecentSearch(validA, validB),
                new RecentSearch(validA, validB),
                new RecentSearch(unmapped, validB),
                new RecentSearch(validA, validA)));
        assertEquals(1, sanitized.size());
        assertEquals("A \u2192 B", sanitized.get(0).label());
    }

    @Test
    public void recentCodecRoundTripsRealEndpointsAndRejectsCorruptJson() {
        SearchEndpoint source = new SearchEndpoint(
                "s1", "Saved Stand", "Saved stop \u00b7 SVD", "SVD",
                10.12345, 76.54321, true, StopType.STAND,
                SearchEndpoint.Origin.SAVED_STOP);
        SearchEndpoint destination = new SearchEndpoint(
                "osm:123", "Online Place", "Full online place name", null,
                10.22222, 76.33333, true, StopType.PASSING_STOP,
                SearchEndpoint.Origin.ONLINE_PLACE);
        String encoded = RecentSearchCodec.encode(Collections.singletonList(
                new RecentSearch(source, destination)));

        List<RecentSearch> decoded = RecentSearchCodec.decode(encoded);
        assertEquals(1, decoded.size());
        SearchEndpoint restoredSource = decoded.get(0).source;
        SearchEndpoint restoredDest = decoded.get(0).destination;
        assertEquals("s1", restoredSource.id);
        assertEquals("Saved Stand", restoredSource.label);
        assertEquals("SVD", restoredSource.stopCode);
        assertEquals(10.12345, restoredSource.latitude, 0.0);
        assertEquals(76.54321, restoredSource.longitude, 0.0);
        assertEquals(StopType.STAND, restoredSource.stopType);
        assertEquals(SearchEndpoint.Origin.SAVED_STOP, restoredSource.origin);
        assertEquals("osm:123", restoredDest.id);
        assertEquals(10.22222, restoredDest.latitude, 0.0);
        assertEquals(SearchEndpoint.Origin.ONLINE_PLACE, restoredDest.origin);
        assertNull(restoredDest.stopCode);

        assertTrue(RecentSearchCodec.decode(null).isEmpty());
        assertTrue(RecentSearchCodec.decode("not json").isEmpty());
        assertTrue(RecentSearchCodec.decode("{}").isEmpty());
    }

    @Test
    public void autocompleteMergerKeepsLocalFirstAndDeduplicatesOnline() {
        SearchEndpoint local = endpoint("Shared Stand", 10.1, 76.1);
        SearchEndpoint duplicateOnline = new SearchEndpoint(
                "osm:dup", "Shared Stand", "Online duplicate", null,
                10.1, 76.1, true, StopType.STAND,
                SearchEndpoint.Origin.ONLINE_PLACE);
        SearchEndpoint uniqueOnline = new SearchEndpoint(
                "osm:unique", "Unique Online", "Online detail", null,
                10.2, 76.2, true, StopType.MAJOR_HUB,
                SearchEndpoint.Origin.ONLINE_PLACE);
        SearchEndpoint unmappedOnline = new SearchEndpoint(
                "osm:bad", "Bad Online", "", null, 0.0, 0.0, false,
                StopType.PASSING_STOP, SearchEndpoint.Origin.ONLINE_PLACE);

        List<SearchEndpoint> merged = SearchAutocompleteEngine.merge(
                Collections.singletonList(local),
                Arrays.asList(duplicateOnline, uniqueOnline, unmappedOnline));
        assertEquals(2, merged.size());
        assertSame(local, merged.get(0));
        assertSame(uniqueOnline, merged.get(1));
    }

    @Test
    public void busLookupMatchesLocalNameFleetAndLinkedRouteAndCountsForwardBuses() {
        StopEntity alpha = stop(
                "s1", "Alpha Stand", "ALP", StopType.STAND, 10.0, 76.0, true);
        StopEntity beta = stop(
                "s2", "Beta Hub", "BET", StopType.MAJOR_HUB, 10.2, 76.2, true);
        RouteEntity route = new RouteEntity(
                "r1", "Alpha to Beta", "s1", "s2", 10.0, 900L,
                null, "test", 1L);
        RouteStopEntity first = new RouteStopEntity("r1", "s1", 0, 0.0, 0L, true);
        RouteStopEntity second = new RouteStopEntity("r1", "s2", 1, 10.0, 900L, true);

        BusEntity fastBus = new BusEntity(
                "Fast Express", "KL-01-1234", Operator.KSRTC, ServiceClass.FP, 420, null);
        fastBus.busId = 1L;
        BusEntity localBus = new BusEntity(
                "Local Shuttle", "KL-02-5678", Operator.PRIVATE, ServiceClass.ORD, null, null);
        localBus.busId = 2L;
        BusEntity unlinkedBus = new BusEntity(
                "Unlinked Bus", "KL-03-9999", Operator.OTHER, ServiceClass.ORD, null, null);
        unlinkedBus.busId = 3L;

        SearchLocalData data = new SearchLocalData(
                Arrays.asList(fastBus, localBus, unlinkedBus),
                Arrays.asList(new BusRouteEntity(1L, "r1"), new BusRouteEntity(2L, "r1")),
                Collections.singletonList(route),
                Arrays.asList(alpha, beta),
                Arrays.asList(first, second));

        List<SearchBusLookup.BusMatch> byName = SearchBusLookup.match(data, "fast express");
        assertEquals(1, byName.size());
        assertEquals("Fast Express (KL-01-1234)", byName.get(0).label);
        assertTrue(byName.get(0).routesSummary().contains("ALP \u2192 BET"));

        List<SearchBusLookup.BusMatch> byFleet = SearchBusLookup.match(data, "kl-01");
        assertEquals(1, byFleet.size());
        assertEquals(1L, byFleet.get(0).bus.busId);

        List<SearchBusLookup.BusMatch> byRoute = SearchBusLookup.match(data, "ALP");
        assertEquals(2, byRoute.size());
        assertTrue(SearchBusLookup.match(data, "no such bus").isEmpty());
        assertTrue(SearchBusLookup.match(data, "   ").isEmpty());

        SearchEndpoint source = SearchEndpoint.fromStop(alpha);
        SearchEndpoint destination = SearchEndpoint.fromStop(beta);
        assertEquals(2, SearchBusLookup.countBusesForEndpoints(
                data, source, destination));
        assertEquals(0, SearchBusLookup.countBusesForEndpoints(
                data, destination, source));
        assertEquals(0, SearchBusLookup.countBusesForEndpoints(data, source, null));
    }

    @Test
    public void busLookupWithEmptySavedDatabaseReturnsHonestEmptyResult() {
        SearchLocalData empty = SearchLocalData.empty();
        assertTrue(SearchBusLookup.match(empty, "anything").isEmpty());
        assertEquals(0, SearchBusLookup.countBusesForEndpoints(
                empty, endpoint("A", 10.0, 76.0), endpoint("B", 10.1, 76.1)));
        assertNotNull(SearchBusLookup.match(empty, "x"));
    }

    private static SearchEndpoint endpoint(String label, double lat, double lon) {
        return new SearchEndpoint(
                "id:" + label, label, "", null, lat, lon, true,
                StopType.PASSING_STOP, SearchEndpoint.Origin.SAVED_STOP);
    }

    private static StopEntity stop(
            String id,
            String name,
            String code,
            StopType type,
            double lat,
            double lon,
            boolean hasCoordinates) {
        return new StopEntity(
                id, name, code, type, type != StopType.PASSING_STOP,
                lat, lon, 25, null, "test", hasCoordinates,
                hasCoordinates ? "mapped_bus_stop" : "unresolved");
    }

    private static SavedRouteSeed.Stop catalogueStop(
            String id,
            String name,
            String lat,
            String lon,
            String type) {
        SavedRouteSeed.Stop stop = new SavedRouteSeed.Stop();
        stop.stopId = id;
        stop.name = name;
        stop.latitude = lat == null ? null : Double.parseDouble(lat);
        stop.longitude = lat == null ? null : Double.parseDouble(lon);
        stop.stopType = type;
        return stop;
    }

    private static SavedRouteSeed.Document documentWithStops(
            List<SavedRouteSeed.Stop> stops) {
        SavedRouteSeed.Route route = new SavedRouteSeed.Route();
        route.routeId = "route-test";
        route.name = "Test Route";
        route.stops = new ArrayList<>(stops);
        SavedRouteSeed.Document document = new SavedRouteSeed.Document();
        document.schemaVersion = 1;
        document.routes = Collections.singletonList(route);
        return document;
    }
}
