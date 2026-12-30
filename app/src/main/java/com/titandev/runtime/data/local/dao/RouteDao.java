package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Query;
import androidx.room.Upsert;

import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;

import java.util.List;

@Dao
public interface RouteDao {

    @Upsert
    void upsertRoute(RouteEntity route);

    @Upsert
    void upsertRouteStops(List<RouteStopEntity> routeStops);

    @Delete
    void deleteRoute(RouteEntity route);

    @Query("DELETE FROM route_stops WHERE routeId = :routeId")
    void deleteRouteStopsByRouteId(String routeId);

    @Query("SELECT COUNT(*) FROM route_stops WHERE stopId = :stopId AND routeId != :excludeRouteId")
    int countRouteStopReferencesExcludingRoute(String stopId, String excludeRouteId);

    @Query("SELECT COUNT(*) FROM routes WHERE (originStopId = :stopId OR destinationStopId = :stopId) "
            + "AND routeId != :excludeRouteId")
    int countRouteEndpointReferencesExcludingRoute(String stopId, String excludeRouteId);

    @Query("SELECT * FROM routes ORDER BY lastSyncedMillis DESC")
    LiveData<List<RouteEntity>> observeAllRoutes();

    @Query("SELECT * FROM routes ORDER BY lastSyncedMillis DESC")
    List<RouteEntity> getAllRoutesSync();

    @Query("SELECT * FROM routes WHERE routeId = :routeId LIMIT 1")
    RouteEntity getRouteByIdSync(String routeId);

    @Query("SELECT * FROM routes WHERE routeId = :routeId LIMIT 1")
    LiveData<RouteEntity> observeRouteById(String routeId);

    @Query("SELECT * FROM route_stops WHERE routeId = :routeId ORDER BY sequenceOrder ASC")
    LiveData<List<RouteStopEntity>> observeRouteStops(String routeId);

    @Query("SELECT * FROM route_stops ORDER BY routeId ASC, sequenceOrder ASC")
    LiveData<List<RouteStopEntity>> observeAllRouteStops();

    @Query("SELECT * FROM route_stops ORDER BY routeId ASC, sequenceOrder ASC")
    List<RouteStopEntity> getAllRouteStopsSync();

    @Query("SELECT * FROM route_stops WHERE routeId = :routeId ORDER BY sequenceOrder ASC")
    List<RouteStopEntity> getRouteStopsSync(String routeId);

    @Query("SELECT COUNT(*) FROM routes")
    int countRoutesSync();

    @Query("SELECT COUNT(*) FROM routes")
    LiveData<Integer> observeRouteCount();
}
