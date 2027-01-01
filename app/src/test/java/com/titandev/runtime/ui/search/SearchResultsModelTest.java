package com.titandev.runtime.ui.search;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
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
 * Pure-JVM tests for UI-06 Available buses matching, honest schedule evidence, filters, track
 * selection and inline route edit resolution.
 */
public class SearchResultsModelTest {

    private static final ZoneId UTC = ZoneOffset.UTC;

    @Test
    public void formatsTimesAsPadded12HourLowerCase() {
        assertEquals("03:28 pm", SearchResultsModel.formatTime12h(15 * 60 + 28));
        assertEquals("12:00 am", SearchResultsModel.formatTime12h(0));
        assertEquals("12:05 pm", SearchResultsModel.formatTime12h(12 * 60 + 5));
        assertEquals("11:59 pm", SearchResultsModel.formatTime12h(23 * 60 + 59));
        assertEquals("12:00 am", SearchResultsModel.formatTime12h(24 * 60));
    }

    @Test
    public void matchesOnlyForwardOrderedSavedRoutesAndLinkedBuses() {
        SearchFixture fixture = SearchFixture.create();
        SearchResultsModel.Evaluation evaluation = SearchResultsModel.evaluate(
                fixture.data,
                fixture.observations,
                fixture.alphaEndpoint,
                fixture.gammaEndpoint,
                new SearchResultsModel.FilterState(),
                15 * 60,
                UTC,
                false,
                false);

        assertEquals(SearchResultsModel.State.CONTENT, evaluation.state);
        assertEquals(1, evaluation.matchedRoutes.size());
        assertEquals("r1", evaluation.matchedRoutes.get(0).routeId);
        assertEquals(3, evaluation.allItems.size());
        assertEquals(3, evaluation.filteredCount());
        assertFalse("Reverse-route bus must not appear", containsBus(evaluation.allItems, 4L));
        assertTrue(evaluation.hasTrackableSelection());
        assertEquals("r1", evaluation.trackableRouteId());
    }

    @Test
    public void evidenceWordingIsHonestAndNextBusIsDefensible() {
        SearchFixture fixture = SearchFixture.create();
        SearchResultsModel.Evaluation evaluation = SearchResultsModel.evaluate(
                fixture.data,
                fixture.observations,
                fixture.alphaEndpoint,
                fixture.gammaEndpoint,
                new SearchResultsModel.FilterState(),
                15 * 60,
                UTC,
                false,
                false);

        SearchResultsModel.ResultItem usual = findItem(evaluation.allItems, 1L);
        assertNotNull(usual);
        assertEquals(SearchResultsModel.EvidenceKind.USUAL, usual.evidenceKind);
        assertEquals("03:28 pm", usual.timeLabel);
        assertEquals("Usually departs at 03:28 pm \u00b7 User-entered", usual.evidenceText);
        assertEquals("KSRTC", usual.operatorLabel());
        assertEquals("Fast Passenger", usual.serviceClassLabel());
        assertTrue(usual.metaText().startsWith("KSRTC \u00b7 "));
        assertTrue(usual.metaText().contains("Alpha to Gamma"));
        assertTrue(usual.hasTimeEvidence());

        SearchResultsModel.ResultItem learned = findItem(evaluation.allItems, 2L);
        assertNotNull(learned);
        assertEquals(SearchResultsModel.EvidenceKind.LEARNED, learned.evidenceKind);
        assertEquals("03:45 pm", learned.timeLabel);
        assertEquals("Usually departs at 03:45 pm \u00b7 Learned from 3 journeys (overall pattern)",
                learned.evidenceText);
        assertEquals(3, learned.evidenceTripCount);

        SearchResultsModel.ResultItem unrecorded = findItem(evaluation.allItems, 3L);
        assertNotNull(unrecorded);
        assertEquals(SearchResultsModel.EvidenceKind.UNRECORDED, unrecorded.evidenceKind);
        assertEquals("", unrecorded.timeLabel);
        assertEquals("Usual departure not recorded", unrecorded.evidenceText);
        assertFalse(unrecorded.hasTimeEvidence());
        assertFalse(unrecorded.evidenceText.toLowerCase().contains("live"));
        assertFalse(unrecorded.evidenceText.toLowerCase().contains("verified"));

        assertNotNull(evaluation.primary);
        assertEquals(1L, evaluation.primary.busId);
        assertTrue(evaluation.primaryFeatured);
        assertEquals(2, evaluation.otherItems.size());
        assertEquals(2L, evaluation.otherItems.get(0).busId);
        assertEquals(3L, evaluation.otherItems.get(1).busId);
    }

    @Test
    public void insufficientOrManualHistoryNeverBecomesLearnedEvidence() {
        SearchFixture fixture = SearchFixture.create();
        List<ScheduleEvidence.TripObservation> observations = new ArrayList<>();
        observations.add(validObservation("r1", 2L, ServiceClass.LS, 15, 45));
        observations.add(validObservation("r1", 2L, ServiceClass.LS, 15, 46));
        observations.add(new ScheduleEvidence.TripObservation(
                "r1", 2L, ServiceClass.LS, JourneyStatus.COMPLETED,
                timestamp(15, 47), timestamp(16, 47), true, false));
        observations.add(new ScheduleEvidence.TripObservation(
                "r1", 2L, ServiceClass.LS, JourneyStatus.COMPLETED,
                timestamp(15, 48), timestamp(16, 48), false, true));

        SearchResultsModel.Evaluation evaluation = SearchResultsModel.evaluate(
                fixture.data, observations, fixture.alphaEndpoint, fixture.gammaEndpoint,
                new SearchResultsModel.FilterState(), 15 * 60, UTC, false, false);

        SearchResultsModel.ResultItem learnedBus = findItem(evaluation.allItems, 2L);
        assertNotNull(learnedBus);
        assertEquals(SearchResultsModel.EvidenceKind.UNRECORDED, learnedBus.evidenceKind);
        assertEquals("Usual departure not recorded", learnedBus.evidenceText);
        assertEquals("", learnedBus.timeLabel);
    }

    @Test
    public void savedTripRowsFeedEvidenceAndLearnOnlyFromValidCompletedTrips() {
        SearchFixture fixture = SearchFixture.create();
        List<TripEntity> trips = Arrays.asList(
                completedTrip("r1", 2L, ServiceClass.LS, 15, 45),
                completedTrip("r1", 2L, ServiceClass.LS, 15, 46),
                completedTrip("r1", 2L, ServiceClass.LS, 15, 44));
        SearchLocalData dataWithTrips = new SearchLocalData(
                fixture.data.buses,
                fixture.data.busRoutes,
                new ArrayList<>(fixture.data.routesById.values()),
                fixture.data.stops,
                fixture.data.routeStops,
                trips);

        SearchResultsModel.Evaluation evaluation = SearchResultsModel.evaluate(
                dataWithTrips,
                fixture.alphaEndpoint,
                fixture.gammaEndpoint,
                new SearchResultsModel.FilterState(),
                15 * 60,
                UTC,
                false,
                false);

        SearchResultsModel.ResultItem learned = findItem(evaluation.allItems, 2L);
        assertNotNull(learned);
        assertEquals(SearchResultsModel.EvidenceKind.LEARNED, learned.evidenceKind);
        assertEquals("Usually departs at 03:45 pm \u00b7 Learned from 3 journeys (overall pattern)",
                learned.evidenceText);
    }

    @Test
    public void filtersApplyRealGroupsAndPruneStaleSelections() {
        SearchFixture fixture = SearchFixture.create();
        SearchResultsModel.FilterState filters = new SearchResultsModel.FilterState();
        SearchResultsModel.Evaluation base = SearchResultsModel.evaluate(
                fixture.data, fixture.observations, fixture.alphaEndpoint,
                fixture.gammaEndpoint, filters, 15 * 60, UTC, false, false);

        assertEquals(1, base.options.routes.size());
        assertEquals(Arrays.asList(Operator.KSRTC, Operator.PRIVATE, Operator.OTHER),
                base.options.operators);
        assertEquals(Arrays.asList(ServiceClass.ORD, ServiceClass.LS, ServiceClass.FP),
                base.options.serviceClasses);
        assertEquals(3, base.options.buses.size());
        assertEquals(Arrays.asList(
                        SearchResultsModel.EvidenceKind.USUAL,
                        SearchResultsModel.EvidenceKind.LEARNED,
                        SearchResultsModel.EvidenceKind.UNRECORDED),
                base.options.evidenceKinds);

        filters.operators.add(Operator.PRIVATE);
        SearchResultsModel.Evaluation byOperator = SearchResultsModel.evaluate(
                fixture.data, fixture.observations, fixture.alphaEndpoint,
                fixture.gammaEndpoint, filters, 15 * 60, UTC, false, false);
        assertEquals(1, byOperator.filteredCount());
        assertEquals(2L, byOperator.primary.busId);

        filters.clear();
        filters.serviceClasses.add(ServiceClass.ORD);
        filters.evidenceKinds.add(SearchResultsModel.EvidenceKind.UNRECORDED);
        SearchResultsModel.Evaluation combined = SearchResultsModel.evaluate(
                fixture.data, fixture.observations, fixture.alphaEndpoint,
                fixture.gammaEndpoint, filters, 15 * 60, UTC, false, false);
        assertEquals(1, combined.filteredCount());
        assertEquals(3L, combined.primary.busId);
        assertFalse("Untimed primary must not be featured as Next bus",
                combined.primaryFeatured);

        filters.clear();
        filters.busIds.add(2L);
        SearchResultsModel.Evaluation byBus = SearchResultsModel.evaluate(
                fixture.data, fixture.observations, fixture.alphaEndpoint,
                fixture.gammaEndpoint, filters, 15 * 60, UTC, false, false);
        assertEquals(1, byBus.filteredCount());
        assertEquals(2L, byBus.primary.busId);

        filters.clear();
        filters.routeIds.add("r2");
        SearchResultsModel.Evaluation filteredEmpty = SearchResultsModel.evaluate(
                fixture.data, fixture.observations, fixture.alphaEndpoint,
                fixture.gammaEndpoint, filters, 15 * 60, UTC, false, false);
        assertEquals(SearchResultsModel.State.FILTERED_EMPTY, filteredEmpty.state);
        assertTrue(filters.prune(filteredEmpty.options));
        assertTrue(filters.isEmpty());
        SearchResultsModel.Evaluation afterPrune = SearchResultsModel.evaluate(
                fixture.data, fixture.observations, fixture.alphaEndpoint,
                fixture.gammaEndpoint, filters, 15 * 60, UTC, false, false);
        assertEquals(SearchResultsModel.State.CONTENT, afterPrune.state);
    }

    @Test
    public void emptyLoadingErrorAndReverseStatesAreDistinct() {
        SearchFixture fixture = SearchFixture.create();
        SearchResultsModel.FilterState filters = new SearchResultsModel.FilterState();

        SearchResultsModel.Evaluation empty = SearchResultsModel.evaluate(
                SearchLocalData.empty(), null, fixture.alphaEndpoint, fixture.gammaEndpoint,
                filters, 0, UTC, false, false);
        assertEquals(SearchResultsModel.State.NO_ROUTE_MATCH, empty.state);
        assertEquals(0, empty.filteredCount());

        SearchLocalData noBuses = new SearchLocalData(
                Collections.emptyList(),
                Collections.emptyList(),
                new ArrayList<>(fixture.data.routesById.values()),
                fixture.data.stops,
                fixture.data.routeStops);
        SearchResultsModel.Evaluation noSaved = SearchResultsModel.evaluate(
                noBuses, null, fixture.alphaEndpoint, fixture.gammaEndpoint,
                filters, 0, UTC, false, false);
        assertEquals(SearchResultsModel.State.NO_SAVED_BUSES, noSaved.state);
        assertEquals(1, noSaved.matchedRoutes.size());
        assertTrue(noSaved.allItems.isEmpty());

        SearchResultsModel.Evaluation loading = SearchResultsModel.evaluate(
                fixture.data, fixture.alphaEndpoint, fixture.gammaEndpoint,
                filters, 0, UTC, true, false);
        assertEquals(SearchResultsModel.State.LOADING, loading.state);
        SearchResultsModel.Evaluation error = SearchResultsModel.evaluate(
                fixture.data, fixture.alphaEndpoint, fixture.gammaEndpoint,
                filters, 0, UTC, false, true);
        assertEquals(SearchResultsModel.State.ERROR, error.state);

        SearchResultsModel.Evaluation reverse = SearchResultsModel.evaluate(
                fixture.data, fixture.observations, fixture.gammaEndpoint,
                fixture.alphaEndpoint, filters, 15 * 60, UTC, false, false);
        assertEquals(SearchResultsModel.State.CONTENT, reverse.state);
        assertEquals(1, reverse.matchedRoutes.size());
        assertEquals("r2", reverse.matchedRoutes.get(0).routeId);
        assertEquals(1, reverse.allItems.size());
        assertEquals(4L, reverse.allItems.get(0).busId);
    }

    @Test
    public void trackSelectionUsesRealEnumClassesAndLinkedBuses() {
        SearchFixture fixture = SearchFixture.create();
        SearchResultsModel.Evaluation evaluation = SearchResultsModel.evaluate(
                fixture.data, fixture.observations, fixture.alphaEndpoint,
                fixture.gammaEndpoint, new SearchResultsModel.FilterState(),
                15 * 60, UTC, false, false);

        assertEquals(Arrays.asList(ServiceClass.ORD, ServiceClass.LS, ServiceClass.FP),
                SearchResultsModel.trackableServiceClasses(evaluation));
        List<SearchResultsModel.ResultItem> fpBuses =
                SearchResultsModel.trackableBusesForClass(evaluation, ServiceClass.FP);
        assertEquals(1, fpBuses.size());
        assertEquals(1L, fpBuses.get(0).busId);

        SearchResultsModel.ResultItem chosen = SearchResultsModel.resolveTrackSelection(
                evaluation, ServiceClass.LS, null);
        assertNotNull(chosen);
        assertEquals(2L, chosen.busId);
        assertEquals(ServiceClass.LS, chosen.serviceClass);
        assertEquals(Operator.PRIVATE, chosen.operator);
        assertEquals("r1", chosen.routeId);

        SearchResultsModel.ResultItem fallback = SearchResultsModel.resolveTrackSelection(
                evaluation, ServiceClass.ORD, 999L);
        assertNotNull(fallback);
        assertEquals(3L, fallback.busId);

        assertNull(SearchResultsModel.resolveTrackSelection(
                evaluation, ServiceClass.SF, null));
        assertNull(SearchResultsModel.resolveTrackSelection(null, ServiceClass.LS, null));
        assertTrue(SearchResultsModel.trackableServiceClasses(null).isEmpty());
    }

    @Test
    public void routeEditResolutionPreservesUnchangedAndValidatesExactLocalMatches() {
        StopEntity alpha = stop(
                "s1", "Alpha Stand", "ALP", StopType.STAND, 10.0, 76.0);
        StopEntity beta = stop(
                "s2", "Beta Hub", "BET", StopType.MAJOR_HUB, 10.2, 76.2);
        StopEntity passing = stop(
                "s3", "Passing Stop", null, StopType.PASSING_STOP, 10.3, 76.3);
        SavedRouteSeed.Stop catalogueStop = new SavedRouteSeed.Stop();
        catalogueStop.stopId = "c1";
        catalogueStop.name = "Gamma Stop";
        catalogueStop.latitude = 10.4;
        catalogueStop.longitude = 76.4;
        catalogueStop.stopType = "MAJOR_HUB";
        SavedRouteSeed.Route seedRoute = new SavedRouteSeed.Route();
        seedRoute.routeId = "seed-route";
        seedRoute.name = "Seed";
        seedRoute.stops = Collections.singletonList(catalogueStop);
        SavedRouteSeed.Document document = new SavedRouteSeed.Document();
        document.schemaVersion = 1;
        document.routes = Collections.singletonList(seedRoute);

        SearchLocalIndex index = new SearchLocalIndex(
                Arrays.asList(alpha, beta, passing), document);

        SearchEndpoint online = new SearchEndpoint(
                "osm:1", "Online Alpha", "Online place", null,
                10.5, 76.5, true, StopType.PASSING_STOP,
                SearchEndpoint.Origin.ONLINE_PLACE);
        SearchResultsModel.EditResolution unchanged =
                SearchResultsModel.resolveEndpoint(index, "  online alpha ", online);
        assertTrue(unchanged.isOk());
        assertSame(online, unchanged.endpoint);

        SearchResultsModel.EditResolution saved =
                SearchResultsModel.resolveEndpoint(index, "Alpha Stand", null);
        assertTrue(saved.isOk());
        assertEquals("s1", saved.endpoint.id);
        assertEquals(SearchEndpoint.Origin.SAVED_STOP, saved.endpoint.origin);

        SearchResultsModel.EditResolution byCode =
                SearchResultsModel.resolveEndpoint(index, "alp", null);
        assertTrue(byCode.isOk());
        assertEquals("Alpha Stand", byCode.endpoint.label);

        SearchResultsModel.EditResolution catalogue =
                SearchResultsModel.resolveEndpoint(index, "gamma stop", null);
        assertTrue(catalogue.isOk());
        assertEquals(SearchEndpoint.Origin.LOCAL_CATALOGUE, catalogue.endpoint.origin);

        assertEquals(SearchResultsModel.EditCode.BLANK,
                SearchResultsModel.resolveEndpoint(index, "   ", null).code);
        assertEquals(SearchResultsModel.EditCode.UNRESOLVED,
                SearchResultsModel.resolveEndpoint(index, "Alph", null).code);
        assertEquals(SearchResultsModel.EditCode.UNRESOLVED,
                SearchResultsModel.resolveEndpoint(index, "Unknown Place", null).code);
        assertEquals(SearchResultsModel.EditCode.UNRESOLVED,
                SearchResultsModel.resolveEndpoint(null, "Alpha Stand", null).code);

        StopEntity duplicateSameName = stop(
                "s4", "Alpha Stand", null, StopType.PASSING_STOP, 10.9, 76.9);
        SearchLocalIndex ambiguousIndex = new SearchLocalIndex(
                Arrays.asList(alpha, duplicateSameName), null);
        assertEquals(SearchResultsModel.EditCode.AMBIGUOUS,
                SearchResultsModel.resolveEndpoint(ambiguousIndex, "Alpha Stand", null).code);
    }

    // ---------------------------------------------------------------------------------------

    private static final class SearchFixture {
        final SearchEndpoint alphaEndpoint;
        final SearchEndpoint gammaEndpoint;
        final SearchLocalData data;
        final List<ScheduleEvidence.TripObservation> observations;

        private SearchFixture(SearchEndpoint alphaEndpoint,
                              SearchEndpoint gammaEndpoint,
                              SearchLocalData data,
                              List<ScheduleEvidence.TripObservation> observations) {
            this.alphaEndpoint = alphaEndpoint;
            this.gammaEndpoint = gammaEndpoint;
            this.data = data;
            this.observations = observations;
        }

        static SearchFixture create() {
            StopEntity alpha = stop(
                    "s1", "Alpha Stand", "ALP", StopType.STAND, 10.0, 76.0);
            StopEntity beta = stop(
                    "s2", "Beta Pass", null, StopType.PASSING_STOP, 10.1, 76.1);
            StopEntity gamma = stop(
                    "s3", "Gamma Stop", null, StopType.PASSING_STOP, 10.2, 76.2);

            RouteEntity route1 = new RouteEntity(
                    "r1", "Alpha to Gamma", "s1", "s3", 12.0, 1200L,
                    null, "test", 1L);
            RouteEntity route2 = new RouteEntity(
                    "r2", "Gamma to Alpha", "s3", "s1", 12.0, 1200L,
                    null, "test", 1L);
            List<RouteStopEntity> routeStops = Arrays.asList(
                    new RouteStopEntity("r1", "s1", 0, 0.0, 0L, true),
                    new RouteStopEntity("r1", "s2", 1, 5.0, 500L, false),
                    new RouteStopEntity("r1", "s3", 2, 12.0, 1200L, true),
                    new RouteStopEntity("r2", "s3", 0, 0.0, 0L, true),
                    new RouteStopEntity("r2", "s1", 1, 12.0, 1200L, true));

            BusEntity usualBus = new BusEntity(
                    "KSRTC Fast", "KL-01-1111", Operator.KSRTC, ServiceClass.FP,
                    15 * 60 + 28, null);
            usualBus.busId = 1L;
            BusEntity learnedBus = new BusEntity(
                    "St. Mary's Bus", "KL-02-2222", Operator.PRIVATE, ServiceClass.LS,
                    null, null);
            learnedBus.busId = 2L;
            BusEntity unrecordedBus = new BusEntity(
                    "Ordinary Local", null, Operator.OTHER, ServiceClass.ORD, null, null);
            unrecordedBus.busId = 3L;
            BusEntity reverseBus = new BusEntity(
                    "Reverse Bus", null, Operator.KSRTC, ServiceClass.ORD, 500, null);
            reverseBus.busId = 4L;

            List<BusRouteEntity> links = Arrays.asList(
                    new BusRouteEntity(1L, "r1"),
                    new BusRouteEntity(2L, "r1"),
                    new BusRouteEntity(3L, "r1"),
                    new BusRouteEntity(4L, "r2"));
            SearchLocalData data = new SearchLocalData(
                    Arrays.asList(usualBus, learnedBus, unrecordedBus, reverseBus),
                    links,
                    Arrays.asList(route1, route2),
                    Arrays.asList(alpha, beta, gamma),
                    routeStops);

            List<ScheduleEvidence.TripObservation> observations = Arrays.asList(
                    validObservation("r1", 2L, ServiceClass.LS, 15, 45),
                    validObservation("r1", 2L, ServiceClass.LS, 15, 46),
                    validObservation("r1", 2L, ServiceClass.LS, 15, 44));
            return new SearchFixture(
                    SearchEndpoint.fromStop(alpha),
                    SearchEndpoint.fromStop(gamma),
                    data,
                    observations);
        }
    }

    private static boolean containsBus(List<SearchResultsModel.ResultItem> items, long busId) {
        return findItem(items, busId) != null;
    }

    private static SearchResultsModel.ResultItem findItem(
            List<SearchResultsModel.ResultItem> items, long busId) {
        for (SearchResultsModel.ResultItem item : items) {
            if (item.busId == busId) {
                return item;
            }
        }
        return null;
    }

    private static long timestamp(int hour, int minute) {
        return ZonedDateTime.of(2026, 3, 2, hour, minute, 0, 0, ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli();
    }

    private static ScheduleEvidence.TripObservation validObservation(
            String routeId, long busId, ServiceClass serviceClass, int hour, int minute) {
        long departure = timestamp(hour, minute);
        return new ScheduleEvidence.TripObservation(
                routeId,
                busId,
                serviceClass,
                JourneyStatus.COMPLETED,
                departure,
                departure + 3_600_000L,
                false,
                false);
    }

    private static TripEntity completedTrip(
            String routeId, long busId, ServiceClass serviceClass, int hour, int minute) {
        long departure = timestamp(hour, minute);
        return new TripEntity(
                routeId,
                busId,
                Operator.PRIVATE,
                serviceClass,
                "s1",
                "s3",
                "s1",
                "s1",
                JourneyStatus.COMPLETED,
                departure - 60_000L,
                null,
                null,
                departure,
                null,
                departure + 3_600_000L,
                departure + 3_600_000L,
                departure + 3_600_000L,
                departure + 3_600_000L,
                departure + 3_600_000L,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                1,
                1800L,
                120L,
                0L,
                30.0,
                60.0,
                1200L,
                false,
                false);
    }

    private static StopEntity stop(
            String id,
            String name,
            String code,
            StopType type,
            double lat,
            double lon) {
        return new StopEntity(
                id, name, code, type, type != StopType.PASSING_STOP,
                lat, lon, 25, null, "test", true, "mapped_bus_stop");
    }
}
