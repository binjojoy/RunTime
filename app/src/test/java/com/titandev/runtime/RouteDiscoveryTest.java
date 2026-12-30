package com.titandev.runtime;

import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.RouteDiscovery;
import com.titandev.runtime.domain.ServiceClass;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteDiscoveryTest {

    private static RouteDiscovery.StopSummary stop(String name, String code) {
        return new RouteDiscovery.StopSummary("stop-" + name, name, code);
    }

    private static RouteDiscovery.BusSummary bus(long id, String name, String fleet,
                                                 Operator operator, ServiceClass serviceClass,
                                                 Integer departure) {
        return new RouteDiscovery.BusSummary(
                id, name, fleet, operator, serviceClass, departure);
    }

    private static RouteDiscovery.RouteSummary route(String id, String name,
                                                     String originName, String originCode,
                                                     String destName, String destCode,
                                                     RouteDiscovery.BusSummary... buses) {
        return new RouteDiscovery.RouteSummary(
                id,
                name,
                stop(originName, originCode),
                stop(destName, destCode),
                Arrays.asList(buses));
    }

    private static RouteDiscovery.Query query(String from, String to, Operator operator,
                                              ServiceClass serviceClass, String busText,
                                              Integer departure, int window) {
        return new RouteDiscovery.Query(
                from, to, operator, serviceClass, busText, departure, window);
    }

    @Test
    public void emptyQueryReturnsEveryRouteAndNoBusFilter() {
        RouteDiscovery.RouteSummary r1 = route("r1", "Route 1", "Aluva", "AWY",
                "Kothamangalam", "KDLM");
        RouteDiscovery.RouteSummary r2 = route("r2", "Route 2", "Angamaly", "ANG",
                "Perumbavoor", "PBVR");

        RouteDiscovery.Result result = RouteDiscovery.discover(
                Arrays.asList(r1, r2), RouteDiscovery.Query.empty());

        assertEquals(2, result.routes.size());
        assertFalse(result.hasBusFilter);
        assertFalse(RouteDiscovery.hasAnyFilter(RouteDiscovery.Query.empty()));
        assertFalse(RouteDiscovery.hasAnyFilter(query("  ", "", null, null, null, null, 60)));
    }

    @Test
    public void endpointFiltersMatchStopNameCodeAndRouteName() {
        RouteDiscovery.RouteSummary route = route("r1", "Aluva - Kothamangalam",
                "Aluva", "AWY", "Kothamangalam", "KDLM");
        List<RouteDiscovery.RouteSummary> routes = Collections.singletonList(route);

        assertEquals(1, RouteDiscovery.discover(
                routes, query("awy", null, null, null, null, null, 60)).routes.size());
        assertEquals(1, RouteDiscovery.discover(
                routes, query("aluva", "kdlm", null, null, null, null, 60)).routes.size());
        assertEquals(0, RouteDiscovery.discover(
                routes, query("aluva", "perumbavoor", null, null, null, null, 60)).routes.size());
        assertEquals(1, RouteDiscovery.discover(
                routes, query("aluva - koth", null, null, null, null, null, 60)).routes.size());
        assertTrue(RouteDiscovery.hasActiveEndpointFilter(
                query("aluva", null, null, null, null, null, 60)));
        assertFalse(RouteDiscovery.hasActiveEndpointFilter(
                query(null, " ", null, null, null, null, 60)));
    }

    @Test
    public void busFiltersExcludeRoutesWithoutMatchingLinkedBus() {
        RouteDiscovery.BusSummary ksrtcOrd = bus(
                1L, "Green Line", "KL01AB1234", Operator.KSRTC, ServiceClass.ORD, 420);
        RouteDiscovery.BusSummary privateSf = bus(
                2L, "Express", "KL02CD5678", Operator.PRIVATE, ServiceClass.SF, 540);
        RouteDiscovery.RouteSummary withBuses = route(
                "r1", "Route 1", "Aluva", "AWY", "Kothamangalam", "KDLM",
                ksrtcOrd, privateSf);
        RouteDiscovery.RouteSummary noBuses = route(
                "r2", "Route 2", "Aluva", "AWY", "Perumbavoor", "PBVR");
        List<RouteDiscovery.RouteSummary> routes = Arrays.asList(withBuses, noBuses);

        RouteDiscovery.Result operatorResult = RouteDiscovery.discover(
                routes, query(null, null, Operator.KSRTC, null, null, null, 60));
        assertEquals(1, operatorResult.routes.size());
        assertTrue(operatorResult.hasBusFilter);
        assertEquals(1, operatorResult.routes.get(0).matchingBuses.size());
        assertEquals("Green Line", operatorResult.routes.get(0).matchingBuses.get(0).displayName);

        RouteDiscovery.Result serviceResult = RouteDiscovery.discover(
                routes, query(null, null, null, ServiceClass.SF, null, null, 60));
        assertEquals(1, serviceResult.routes.size());
        assertEquals(2L, serviceResult.routes.get(0).matchingBuses.get(0).busId);

        RouteDiscovery.Result fleetResult = RouteDiscovery.discover(
                routes, query(null, null, null, null, "kl02cd", null, 60));
        assertEquals(1, fleetResult.routes.size());
        assertEquals(2L, fleetResult.routes.get(0).matchingBuses.get(0).busId);

        RouteDiscovery.Result nameResult = RouteDiscovery.discover(
                routes, query(null, null, null, null, "green", null, 60));
        assertEquals(1, nameResult.routes.size());
        assertEquals(1L, nameResult.routes.get(0).matchingBuses.get(0).busId);

        RouteDiscovery.Result combinedResult = RouteDiscovery.discover(
                routes, query(null, null, Operator.PRIVATE, ServiceClass.ORD, null, null, 60));
        assertTrue(combinedResult.routes.isEmpty());
        assertTrue(RouteDiscovery.hasActiveBusFilter(
                query(null, null, Operator.PRIVATE, null, null, null, 60)));
    }

    @Test
    public void departureFilterUsesUsualDepartureWindowWithMidnightWrap() {
        RouteDiscovery.BusSummary late = bus(
                1L, "Late", null, Operator.KSRTC, ServiceClass.TT, 23 * 60 + 50);
        RouteDiscovery.BusSummary early = bus(
                2L, "Early", null, Operator.KSRTC, ServiceClass.TT, 5);
        RouteDiscovery.BusSummary noDeparture = bus(
                3L, "Unknown", null, Operator.KSRTC, ServiceClass.TT, null);
        RouteDiscovery.RouteSummary route = route(
                "r1", "Route 1", "Aluva", "AWY", "Kothamangalam", "KDLM",
                late, early, noDeparture);
        List<RouteDiscovery.RouteSummary> routes = Collections.singletonList(route);

        RouteDiscovery.Result nearMidnight = RouteDiscovery.discover(
                routes, query(null, null, null, null, null, 5, 30));
        assertEquals(1, nearMidnight.routes.size());
        assertEquals(2, nearMidnight.routes.get(0).matchingBuses.size());

        RouteDiscovery.Result midday = RouteDiscovery.discover(
                routes, query(null, null, null, null, null, 12 * 60, 60));
        assertTrue(midday.routes.isEmpty());

        assertEquals(15, RouteDiscovery.minuteDistance(23 * 60 + 55, 10));
        assertEquals(30, RouteDiscovery.minuteDistance(5, 35));
    }

    @Test
    public void routesTabSearchMatchesEndpointsAndBusNameOrRegistration() {
        RouteDiscovery.BusSummary bus = bus(
                1L, "Green Express", "KL-07-CQ-4412",
                Operator.KSRTC, ServiceClass.FP, 9 * 60);
        RouteDiscovery.RouteSummary route = route(
                "r1", "Saved Corridor", "Alpha Stand", "ALP", "Beta Town", "BET", bus);
        List<RouteDiscovery.RouteSummary> routes = Collections.singletonList(route);

        assertEquals(1, RouteDiscovery.discoverTab(
                routes, new RouteDiscovery.RoutesTabQuery(
                        "alpha", null, null, null, null, null)).routes.size());
        assertEquals(1, RouteDiscovery.discoverTab(
                routes, new RouteDiscovery.RoutesTabQuery(
                        "beta", null, null, null, null, null)).routes.size());
        assertEquals(1, RouteDiscovery.discoverTab(
                routes, new RouteDiscovery.RoutesTabQuery(
                        "green", null, null, null, null, null)).routes.size());
        assertEquals(1, RouteDiscovery.discoverTab(
                routes, new RouteDiscovery.RoutesTabQuery(
                        "cq-4412", null, null, null, null, null)).routes.size());
        assertEquals(0, RouteDiscovery.discoverTab(
                routes, new RouteDiscovery.RoutesTabQuery(
                        "missing", null, null, null, null, null)).routes.size());
    }

    @Test
    public void routesTabBusFiltersUseAnyLinkedBusAndOrServiceClasses() {
        RouteDiscovery.BusSummary morningOrd = bus(
                1L, "Morning", "KL-1", Operator.KSRTC, ServiceClass.ORD, 6 * 60);
        RouteDiscovery.BusSummary eveningSf = bus(
                2L, "Evening", "KL-2", Operator.PRIVATE, ServiceClass.SF, 19 * 60);
        RouteDiscovery.BusSummary nightFp = bus(
                3L, "Night", "KL-3", Operator.OTHER, ServiceClass.FP, 23 * 60);
        RouteDiscovery.RouteSummary route = route(
                "r1", "Corridor", "Alpha", null, "Beta", null,
                morningOrd, eveningSf, nightFp);
        List<RouteDiscovery.RouteSummary> routes = Collections.singletonList(route);

        java.util.Set<ServiceClass> classes = new java.util.HashSet<>(
                Arrays.asList(ServiceClass.SF, ServiceClass.TT));
        RouteDiscovery.RoutesTabQuery query = new RouteDiscovery.RoutesTabQuery(
                null, null, null, RouteDiscovery.TimeBucket.EVENING,
                Operator.PRIVATE, classes);
        RouteDiscovery.Result result = RouteDiscovery.discoverTab(routes, query);
        assertEquals(1, result.routes.size());
        assertEquals(1, result.routes.get(0).matchingBuses.size());
        assertEquals("Evening", result.routes.get(0).matchingBuses.get(0).displayName);

        // Operator matches one bus while service class matches another: any-bus semantics.
        RouteDiscovery.RoutesTabQuery mixed = new RouteDiscovery.RoutesTabQuery(
                null, null, null, null, Operator.KSRTC,
                Collections.singleton(ServiceClass.FP));
        assertEquals(0, RouteDiscovery.discoverTab(routes, mixed).routes.size());
    }

    @Test
    public void routesTabTimeBucketsAndActiveCount() {
        assertTrue(RouteDiscovery.matchesTimeBucket(
                5 * 60, RouteDiscovery.TimeBucket.MORNING));
        assertFalse(RouteDiscovery.matchesTimeBucket(
                12 * 60, RouteDiscovery.TimeBucket.MORNING));
        assertTrue(RouteDiscovery.matchesTimeBucket(
                12 * 60, RouteDiscovery.TimeBucket.AFTERNOON));
        assertTrue(RouteDiscovery.matchesTimeBucket(
                17 * 60, RouteDiscovery.TimeBucket.EVENING));
        assertFalse(RouteDiscovery.matchesTimeBucket(
                21 * 60, RouteDiscovery.TimeBucket.EVENING));
        assertTrue(RouteDiscovery.matchesTimeBucket(
                21 * 60, RouteDiscovery.TimeBucket.NIGHT));
        assertTrue(RouteDiscovery.matchesTimeBucket(
                4 * 60 + 59, RouteDiscovery.TimeBucket.NIGHT));
        assertFalse(RouteDiscovery.matchesTimeBucket(
                null, RouteDiscovery.TimeBucket.NIGHT));

        java.util.Set<ServiceClass> classes = new java.util.HashSet<>(
                Arrays.asList(ServiceClass.ORD, ServiceClass.SF));
        RouteDiscovery.RoutesTabQuery query = new RouteDiscovery.RoutesTabQuery(
                "search", "src", "dst", RouteDiscovery.TimeBucket.MORNING,
                Operator.KSRTC, classes);
        assertEquals(6, query.activeFilterCount());
        assertTrue(query.hasActiveFilters());
        assertTrue(query.hasAnyFilterOrSearch());
        assertEquals(0, RouteDiscovery.RoutesTabQuery.empty().activeFilterCount());
        assertFalse(new RouteDiscovery.RoutesTabQuery(
                "search", null, null, null, null, null).hasActiveFilters());
    }
}
