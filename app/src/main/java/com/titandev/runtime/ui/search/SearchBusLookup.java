package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.ui.routes.RouteScheduleFormatter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Local saved-bus lookup and endpoint association rules for Search. It searches only Room
 * {@code BusEntity} rows and their real {@code bus_routes} associations; no network or live
 * vehicle feed is involved.
 */
public final class SearchBusLookup {

    private static final int MAX_RESULTS = 12;

    private SearchBusLookup() {
    }

    public static final class RouteAssociation {
        @NonNull
        public final String routeId;

        @NonNull
        public final String label;

        RouteAssociation(@NonNull String routeId, @NonNull String label) {
            this.routeId = routeId;
            this.label = label;
        }
    }

    public static final class BusMatch {
        @NonNull
        public final BusEntity bus;

        @NonNull
        public final String label;

        @NonNull
        public final List<RouteAssociation> routes;

        BusMatch(@NonNull BusEntity bus,
                 @NonNull String label,
                 @NonNull List<RouteAssociation> routes) {
            this.bus = bus;
            this.label = label;
            this.routes = Collections.unmodifiableList(new ArrayList<>(routes));
        }

        @NonNull
        public String routesSummary() {
            if (routes.isEmpty()) {
                return "No saved route linked";
            }
            List<String> labels = new ArrayList<>();
            for (RouteAssociation route : routes) {
                if (!route.label.trim().isEmpty() && !labels.contains(route.label)) {
                    labels.add(route.label);
                }
            }
            StringBuilder builder = new StringBuilder();
            for (String label : labels) {
                if (builder.length() > 0) {
                    builder.append(" \u00b7 ");
                }
                builder.append(label);
            }
            return builder.toString();
        }
    }

    @NonNull
    public static List<BusMatch> match(@NonNull SearchLocalData data, @Nullable String query) {
        String normalized = SearchEndpoint.normalize(query);
        if (normalized.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, List<RouteAssociation>> associationsByBus = buildAssociations(data);
        List<BusMatch> matches = new ArrayList<>();
        for (BusEntity bus : data.buses) {
            if (bus == null) {
                continue;
            }
            List<RouteAssociation> associations = associationsByBus.get(bus.busId);
            if (associations == null) {
                associations = Collections.emptyList();
            }
            boolean directMatch = SearchEndpoint.normalize(bus.displayName).contains(normalized)
                    || SearchEndpoint.normalize(bus.fleetOrRegNumber).contains(normalized);
            boolean routeMatch = false;
            for (RouteAssociation association : associations) {
                if (SearchEndpoint.normalize(association.label).contains(normalized)) {
                    routeMatch = true;
                    break;
                }
            }
            if (!directMatch && !routeMatch) {
                continue;
            }
            matches.add(new BusMatch(bus, RouteScheduleFormatter.busLabel(bus), associations));
            if (matches.size() >= MAX_RESULTS) {
                break;
            }
        }
        return matches;
    }

    @NonNull
    private static Map<Long, List<RouteAssociation>> buildAssociations(
            @NonNull SearchLocalData data) {
        Map<Long, List<RouteAssociation>> result = new HashMap<>();
        for (BusRouteEntity link : data.busRoutes) {
            if (link == null) {
                continue;
            }
            List<RouteAssociation> associations = result.get(link.busId);
            if (associations == null) {
                associations = new ArrayList<>();
                result.put(link.busId, associations);
            }
            if (link.routeId == null) {
                continue;
            }
            for (RouteAssociation existing : associations) {
                if (existing.routeId.equals(link.routeId)) {
                    associations.remove(existing);
                    break;
                }
            }
            associations.add(new RouteAssociation(link.routeId, routeLabel(data, link.routeId)));
        }
        return result;
    }

    @NonNull
    private static String routeLabel(@NonNull SearchLocalData data, @NonNull String routeId) {
        RouteEntity route = data.routesById.get(routeId);
        if (route == null) {
            return routeId;
        }
        return RouteScheduleFormatter.routeLabel(
                route,
                data.stopsById.get(route.originStopId),
                data.stopsById.get(route.destinationStopId));
    }

    /**
     * Counts distinct saved buses linked to saved routes whose ordered stops contain both
     * selected endpoints with the source before the destination.
     */
    public static int countBusesForEndpoints(
            @NonNull SearchLocalData data,
            @Nullable SearchEndpoint source,
            @Nullable SearchEndpoint destination) {
        if (source == null || destination == null) {
            return 0;
        }
        Map<String, List<RouteStopEntity>> stopsByRoute = new HashMap<>();
        for (RouteStopEntity routeStop : data.routeStops) {
            if (routeStop == null || routeStop.routeId == null) {
                continue;
            }
            List<RouteStopEntity> ordered = stopsByRoute.get(routeStop.routeId);
            if (ordered == null) {
                ordered = new ArrayList<>();
                stopsByRoute.put(routeStop.routeId, ordered);
            }
            ordered.add(routeStop);
        }
        Set<Long> busIds = new HashSet<>();
        for (Map.Entry<String, List<RouteStopEntity>> entry : stopsByRoute.entrySet()) {
            List<RouteStopEntity> ordered = entry.getValue();
            ordered.sort((first, second) ->
                    Integer.compare(first.sequenceOrder, second.sequenceOrder));
            int sourceIndex = findStopIndex(data, ordered, source);
            int destinationIndex = findStopIndex(data, ordered, destination);
            if (sourceIndex < 0 || destinationIndex < 0 || sourceIndex >= destinationIndex) {
                continue;
            }
            for (BusRouteEntity link : data.busRoutes) {
                if (link != null && entry.getKey().equals(link.routeId)) {
                    busIds.add(link.busId);
                }
            }
        }
        return busIds.size();
    }

    private static int findStopIndex(
            @NonNull SearchLocalData data,
            @NonNull List<RouteStopEntity> orderedStops,
            @NonNull SearchEndpoint endpoint) {
        for (int index = 0; index < orderedStops.size(); index++) {
            RouteStopEntity routeStop = orderedStops.get(index);
            StopEntity stop = data.stopsById.get(routeStop.stopId);
            if (stop != null && stopMatchesEndpoint(stop, endpoint)) {
                return index;
            }
        }
        return -1;
    }

    private static boolean stopMatchesEndpoint(
            @NonNull StopEntity stop, @NonNull SearchEndpoint endpoint) {
        if (stop.stopId != null && stop.stopId.equalsIgnoreCase(endpoint.id)) {
            return true;
        }
        return SearchEndpoint.normalize(stop.stopName)
                .equals(SearchEndpoint.normalize(endpoint.label));
    }
}
