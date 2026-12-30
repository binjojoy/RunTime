package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java filtering for saved-route and saved-bus discovery.
 *
 * <p>Filters only inspect data already stored locally: route endpoints/names and the metadata
 * saved on linked buses. A departure-time filter matches the user-entered usual departure on a
 * linked bus within the configured window; it never implies a live or verified timetable.</p>
 */
public final class RouteDiscovery {

    public static final int DEFAULT_DEPARTURE_WINDOW_MINUTES = 60;
    public static final int MINUTES_PER_DAY = 24 * 60;

    /** Usual-departure time buckets offered by the Routes tab filter sheet. */
    public enum TimeBucket {
        ANY,
        MORNING,
        AFTERNOON,
        EVENING,
        NIGHT
    }

    private RouteDiscovery() {
    }

    public static final class StopSummary {
        public final String stopId;
        public final String stopName;
        @Nullable
        public final String stopCode;

        public StopSummary(@Nullable String stopId,
                           @Nullable String stopName,
                           @Nullable String stopCode) {
            this.stopId = stopId != null ? stopId : "";
            this.stopName = stopName != null ? stopName : "";
            this.stopCode = stopCode;
        }
    }

    public static final class BusSummary {
        public final long busId;
        public final String displayName;
        @Nullable
        public final String fleetOrRegNumber;
        @Nullable
        public final Operator operator;
        @Nullable
        public final ServiceClass serviceClass;
        @Nullable
        public final Integer usualDepartureMinuteOfDay;

        public BusSummary(long busId,
                          @Nullable String displayName,
                          @Nullable String fleetOrRegNumber,
                          @Nullable Operator operator,
                          @Nullable ServiceClass serviceClass,
                          @Nullable Integer usualDepartureMinuteOfDay) {
            this.busId = busId;
            this.displayName = displayName != null ? displayName : "";
            this.fleetOrRegNumber = fleetOrRegNumber;
            this.operator = operator;
            this.serviceClass = serviceClass;
            this.usualDepartureMinuteOfDay = usualDepartureMinuteOfDay;
        }
    }

    public static final class RouteSummary {
        public final String routeId;
        public final String routeName;
        public final StopSummary origin;
        public final StopSummary destination;
        public final List<BusSummary> linkedBuses;

        public RouteSummary(@Nullable String routeId,
                            @Nullable String routeName,
                            @NonNull StopSummary origin,
                            @NonNull StopSummary destination,
                            @Nullable List<BusSummary> linkedBuses) {
            this.routeId = routeId != null ? routeId : "";
            this.routeName = routeName != null ? routeName : "";
            this.origin = origin;
            this.destination = destination;
            this.linkedBuses = linkedBuses != null
                    ? Collections.unmodifiableList(new ArrayList<>(linkedBuses))
                    : Collections.emptyList();
        }
    }

    public static final class Query {
        @Nullable
        public final String fromText;
        @Nullable
        public final String toText;
        @Nullable
        public final Operator operator;
        @Nullable
        public final ServiceClass serviceClass;
        @Nullable
        public final String busText;
        @Nullable
        public final Integer departureMinuteOfDay;
        public final int departureWindowMinutes;

        public Query(@Nullable String fromText,
                     @Nullable String toText,
                     @Nullable Operator operator,
                     @Nullable ServiceClass serviceClass,
                     @Nullable String busText,
                     @Nullable Integer departureMinuteOfDay,
                     int departureWindowMinutes) {
            this.fromText = fromText;
            this.toText = toText;
            this.operator = operator;
            this.serviceClass = serviceClass;
            this.busText = busText;
            this.departureMinuteOfDay = departureMinuteOfDay;
            this.departureWindowMinutes = Math.max(0, departureWindowMinutes);
        }

        public static Query empty() {
            return new Query(null, null, null, null, null, null,
                    DEFAULT_DEPARTURE_WINDOW_MINUTES);
        }
    }

    /**
     * Routes-tab filter state. Search matches route endpoints/name or any linked bus
     * name/registration. Endpoint filters are substring matches on the route's origin and
     * destination; time, operator and service-class filters match when <em>any</em> linked bus
     * satisfies them (multi-select service classes are OR-combined). The active-filter count
     * excludes the free-text search query, matching the UI badge semantics.
     */
    public static final class RoutesTabQuery {
        @Nullable public final String searchText;
        @Nullable public final String sourceText;
        @Nullable public final String destinationText;
        @NonNull public final TimeBucket timeBucket;
        @Nullable public final Operator operator;
        @NonNull public final java.util.Set<ServiceClass> serviceClasses;

        public RoutesTabQuery(@Nullable String searchText,
                              @Nullable String sourceText,
                              @Nullable String destinationText,
                              @Nullable TimeBucket timeBucket,
                              @Nullable Operator operator,
                              @Nullable java.util.Set<ServiceClass> serviceClasses) {
            this.searchText = searchText;
            this.sourceText = sourceText;
            this.destinationText = destinationText;
            this.timeBucket = timeBucket != null ? timeBucket : TimeBucket.ANY;
            this.operator = operator;
            java.util.Set<ServiceClass> copy = new java.util.LinkedHashSet<>();
            if (serviceClasses != null) {
                copy.addAll(serviceClasses);
            }
            this.serviceClasses = Collections.unmodifiableSet(copy);
        }

        @NonNull
        public static RoutesTabQuery empty() {
            return new RoutesTabQuery(null, null, null, TimeBucket.ANY, null, null);
        }

        public int activeFilterCount() {
            int count = 0;
            if (!isBlank(sourceText)) {
                count++;
            }
            if (!isBlank(destinationText)) {
                count++;
            }
            if (timeBucket != TimeBucket.ANY) {
                count++;
            }
            if (operator != null) {
                count++;
            }
            count += serviceClasses.size();
            return count;
        }

        public boolean hasActiveFilters() {
            return activeFilterCount() > 0;
        }

        public boolean hasAnyFilterOrSearch() {
            return hasActiveFilters() || !isBlank(searchText);
        }
    }

    public static final class MatchedRoute {
        public final RouteSummary route;
        public final List<BusSummary> matchingBuses;

        public MatchedRoute(@NonNull RouteSummary route, @NonNull List<BusSummary> matchingBuses) {
            this.route = route;
            this.matchingBuses = Collections.unmodifiableList(new ArrayList<>(matchingBuses));
        }
    }

    public static final class Result {
        public final List<MatchedRoute> routes;
        public final boolean hasBusFilter;

        public Result(@NonNull List<MatchedRoute> routes, boolean hasBusFilter) {
            this.routes = Collections.unmodifiableList(new ArrayList<>(routes));
            this.hasBusFilter = hasBusFilter;
        }
    }

    public static boolean hasActiveEndpointFilter(@Nullable Query query) {
        return query != null && (!isBlank(query.fromText) || !isBlank(query.toText));
    }

    public static boolean hasActiveBusFilter(@Nullable Query query) {
        if (query == null) {
            return false;
        }
        return query.operator != null
                || query.serviceClass != null
                || !isBlank(query.busText)
                || query.departureMinuteOfDay != null;
    }

    public static boolean hasAnyFilter(@Nullable Query query) {
        return hasActiveEndpointFilter(query) || hasActiveBusFilter(query);
    }

    @NonNull
    public static Result discover(@Nullable List<RouteSummary> routes, @Nullable Query query) {
        Query safeQuery = query != null ? query : Query.empty();
        boolean busFilterActive = hasActiveBusFilter(safeQuery);
        List<MatchedRoute> matchedRoutes = new ArrayList<>();
        if (routes == null) {
            return new Result(matchedRoutes, busFilterActive);
        }
        for (RouteSummary route : routes) {
            if (route == null || !matchesEndpoints(route, safeQuery)) {
                continue;
            }
            List<BusSummary> matchingBuses = busFilterActive
                    ? matchingBuses(route.linkedBuses, safeQuery)
                    : new ArrayList<>(route.linkedBuses);
            if (busFilterActive && matchingBuses.isEmpty()) {
                continue;
            }
            matchedRoutes.add(new MatchedRoute(route, matchingBuses));
        }
        return new Result(matchedRoutes, busFilterActive);
    }

    @NonNull
    public static Result discoverTab(@Nullable List<RouteSummary> routes,
                                     @Nullable RoutesTabQuery query) {
        RoutesTabQuery safeQuery = query != null ? query : RoutesTabQuery.empty();
        boolean busFilterActive = safeQuery.timeBucket != TimeBucket.ANY
                || safeQuery.operator != null
                || !safeQuery.serviceClasses.isEmpty();
        List<MatchedRoute> matchedRoutes = new ArrayList<>();
        if (routes == null) {
            return new Result(matchedRoutes, busFilterActive);
        }
        String search = normalize(safeQuery.searchText);
        String source = normalize(safeQuery.sourceText);
        String destination = normalize(safeQuery.destinationText);
        for (RouteSummary route : routes) {
            if (route == null) {
                continue;
            }
            if (!source.isEmpty() && !matchesStopContains(route.origin, source)) {
                continue;
            }
            if (!destination.isEmpty() && !matchesStopContains(route.destination, destination)) {
                continue;
            }
            if (!search.isEmpty() && !matchesTabSearch(route, search)) {
                continue;
            }
            List<BusSummary> matchingBuses = matchingBusesTab(route.linkedBuses, safeQuery);
            if (busFilterActive && matchingBuses.isEmpty()) {
                continue;
            }
            matchedRoutes.add(new MatchedRoute(route,
                    busFilterActive ? matchingBuses : new ArrayList<>(route.linkedBuses)));
        }
        return new Result(matchedRoutes, busFilterActive);
    }

    private static boolean matchesTabSearch(@NonNull RouteSummary route, @NonNull String query) {
        if (matchesStopContains(route.origin, query)
                || matchesStopContains(route.destination, query)
                || normalize(route.routeName).contains(query)) {
            return true;
        }
        for (BusSummary bus : route.linkedBuses) {
            if (bus != null
                    && (normalize(bus.displayName).contains(query)
                    || normalize(bus.fleetOrRegNumber).contains(query))) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesStopContains(@NonNull StopSummary stop, @NonNull String query) {
        return normalize(stop.stopName).contains(query)
                || normalize(stop.stopCode).contains(query);
    }

    @NonNull
    private static List<BusSummary> matchingBusesTab(@Nullable List<BusSummary> buses,
                                                      @NonNull RoutesTabQuery query) {
        List<BusSummary> matches = new ArrayList<>();
        if (buses == null) {
            return matches;
        }
        for (BusSummary bus : buses) {
            if (bus != null && matchesBusTab(bus, query)) {
                matches.add(bus);
            }
        }
        return matches;
    }

    public static boolean matchesBusTab(@Nullable BusSummary bus,
                                        @NonNull RoutesTabQuery query) {
        if (bus == null) {
            return false;
        }
        if (query.operator != null && bus.operator != query.operator) {
            return false;
        }
        if (!query.serviceClasses.isEmpty()
                && (bus.serviceClass == null || !query.serviceClasses.contains(bus.serviceClass))) {
            return false;
        }
        if (query.timeBucket != TimeBucket.ANY
                && !matchesTimeBucket(bus.usualDepartureMinuteOfDay, query.timeBucket)) {
            return false;
        }
        return true;
    }

    public static boolean matchesTimeBucket(@Nullable Integer minuteOfDay,
                                            @NonNull TimeBucket bucket) {
        if (bucket == TimeBucket.ANY) {
            return true;
        }
        if (minuteOfDay == null) {
            return false;
        }
        int minute = normalizeMinute(minuteOfDay);
        switch (bucket) {
            case MORNING:
                return minute >= 5 * 60 && minute < 12 * 60;
            case AFTERNOON:
                return minute >= 12 * 60 && minute < 17 * 60;
            case EVENING:
                return minute >= 17 * 60 && minute < 21 * 60;
            case NIGHT:
                return minute >= 21 * 60 || minute < 5 * 60;
            case ANY:
            default:
                return true;
        }
    }

    public static boolean matchesEndpoints(@NonNull RouteSummary route, @Nullable Query query) {
        if (query == null) {
            return true;
        }
        String from = normalize(query.fromText);
        String to = normalize(query.toText);
        String routeName = normalize(route.routeName);
        boolean fromOk = from.isEmpty()
                || matchesStop(route.origin, from)
                || routeName.contains(from);
        boolean toOk = to.isEmpty()
                || matchesStop(route.destination, to)
                || routeName.contains(to);
        return fromOk && toOk;
    }

    public static boolean matchesBus(@Nullable BusSummary bus, @Nullable Query query) {
        if (bus == null) {
            return false;
        }
        if (query == null) {
            return true;
        }
        if (query.operator != null && bus.operator != query.operator) {
            return false;
        }
        if (query.serviceClass != null && bus.serviceClass != query.serviceClass) {
            return false;
        }
        String busQuery = normalize(query.busText);
        if (!busQuery.isEmpty()
                && !normalize(bus.displayName).contains(busQuery)
                && !normalize(bus.fleetOrRegNumber).contains(busQuery)) {
            return false;
        }
        if (query.departureMinuteOfDay != null) {
            if (bus.usualDepartureMinuteOfDay == null) {
                return false;
            }
            if (minuteDistance(
                    bus.usualDepartureMinuteOfDay,
                    query.departureMinuteOfDay) > query.departureWindowMinutes) {
                return false;
            }
        }
        return true;
    }

    @NonNull
    private static List<BusSummary> matchingBuses(@Nullable List<BusSummary> buses,
                                                  @NonNull Query query) {
        List<BusSummary> matches = new ArrayList<>();
        if (buses == null) {
            return matches;
        }
        for (BusSummary bus : buses) {
            if (matchesBus(bus, query)) {
                matches.add(bus);
            }
        }
        return matches;
    }

    private static boolean matchesStop(@NonNull StopSummary stop, @NonNull String query) {
        return normalize(stop.stopName).contains(query)
                || normalize(stop.stopCode).contains(query);
    }

    /**
     * Shortest distance in minutes between two times of day, accounting for midnight wrap.
     */
    public static int minuteDistance(int firstMinuteOfDay, int secondMinuteOfDay) {
        int first = normalizeMinute(firstMinuteOfDay);
        int second = normalizeMinute(secondMinuteOfDay);
        int diff = Math.abs(first - second);
        return Math.min(diff, MINUTES_PER_DAY - diff);
    }

    private static int normalizeMinute(int minuteOfDay) {
        return ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
    }

    @NonNull
    private static String normalize(@Nullable String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}
