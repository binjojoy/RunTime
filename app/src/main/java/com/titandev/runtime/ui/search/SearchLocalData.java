package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of locally saved routes/stops/buses/trips loaded from Room for Search
 * lookups and schedule evidence. Search Results loads only schedule-eligible trips (completed,
 * non-manual, non-synthetic, observed departure, observed in-window stop log) with the same DAO
 * rules used by Home and Routes; there is no live timetable feed.
 */
public final class SearchLocalData {

    @NonNull
    public final List<BusEntity> buses;

    @NonNull
    public final List<BusRouteEntity> busRoutes;

    @NonNull
    public final Map<String, RouteEntity> routesById;

    @NonNull
    public final Map<String, StopEntity> stopsById;

    @NonNull
    public final List<RouteStopEntity> routeStops;

    @NonNull
    public final List<StopEntity> stops;

    @NonNull
    public final List<TripEntity> trips;

    public SearchLocalData(
            @Nullable List<BusEntity> buses,
            @Nullable List<BusRouteEntity> busRoutes,
            @Nullable List<RouteEntity> routes,
            @Nullable List<StopEntity> stops,
            @Nullable List<RouteStopEntity> routeStops) {
        this(buses, busRoutes, routes, stops, routeStops, null);
    }

    public SearchLocalData(
            @Nullable List<BusEntity> buses,
            @Nullable List<BusRouteEntity> busRoutes,
            @Nullable List<RouteEntity> routes,
            @Nullable List<StopEntity> stops,
            @Nullable List<RouteStopEntity> routeStops,
            @Nullable List<TripEntity> trips) {
        List<BusEntity> safeBuses = buses != null ? buses : Collections.emptyList();
        this.buses = Collections.unmodifiableList(new ArrayList<>(safeBuses));
        List<BusRouteEntity> safeLinks =
                busRoutes != null ? busRoutes : Collections.emptyList();
        this.busRoutes = Collections.unmodifiableList(new ArrayList<>(safeLinks));
        List<RouteEntity> safeRoutes = routes != null ? routes : Collections.emptyList();
        Map<String, RouteEntity> routeMap = new HashMap<>();
        for (RouteEntity route : safeRoutes) {
            if (route != null && route.routeId != null) {
                routeMap.put(route.routeId, route);
            }
        }
        this.routesById = Collections.unmodifiableMap(routeMap);
        List<StopEntity> safeStops = stops != null ? stops : Collections.emptyList();
        this.stops = Collections.unmodifiableList(new ArrayList<>(safeStops));
        Map<String, StopEntity> stopMap = new HashMap<>();
        for (StopEntity stop : safeStops) {
            if (stop != null && stop.stopId != null) {
                stopMap.put(stop.stopId, stop);
            }
        }
        this.stopsById = Collections.unmodifiableMap(stopMap);
        List<RouteStopEntity> safeRouteStops =
                routeStops != null ? routeStops : Collections.emptyList();
        this.routeStops = Collections.unmodifiableList(new ArrayList<>(safeRouteStops));
        List<TripEntity> safeTrips = trips != null ? trips : Collections.emptyList();
        this.trips = Collections.unmodifiableList(new ArrayList<>(safeTrips));
    }

    @NonNull
    public static SearchLocalData empty() {
        return new SearchLocalData(null, null, null, null, null, null);
    }
}
