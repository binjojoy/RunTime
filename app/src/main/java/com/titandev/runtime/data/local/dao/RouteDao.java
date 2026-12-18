package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;

import java.util.List;

@Dao
public interface RouteDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertRoute(RouteEntity route);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertRouteStops(List<RouteStopEntity> routeStops);

    @Delete
    void deleteRoute(RouteEntity route);

    @Query("DELETE FROM route_stops WHERE routeId = :routeId")
    void deleteRouteStopsByRouteId(String routeId);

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

    @Query("SELECT * FROM route_stops WHERE routeId = :routeId ORDER BY sequenceOrder ASC")
    List<RouteStopEntity> getRouteStopsSync(String routeId);

    @Query("SELECT COUNT(*) FROM routes")
    int countRoutesSync();
}
