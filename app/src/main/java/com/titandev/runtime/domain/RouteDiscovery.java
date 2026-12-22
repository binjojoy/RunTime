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
