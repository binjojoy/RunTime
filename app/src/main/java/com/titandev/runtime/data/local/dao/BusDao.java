package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;

import java.util.List;

@Dao
public interface BusDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(BusEntity bus);

    @Update
    void update(BusEntity bus);

    @Delete
    void delete(BusEntity bus);

    @Query("SELECT * FROM buses ORDER BY displayName ASC")
    LiveData<List<BusEntity>> observeAllBuses();

    @Query("SELECT * FROM buses ORDER BY displayName ASC")
    List<BusEntity> getAllBusesSync();

    @Query("SELECT b.* FROM buses b "
            + "INNER JOIN bus_routes br ON br.busId = b.busId "
            + "WHERE br.routeId = :routeId "
            + "ORDER BY b.usualDepartureMinuteOfDay ASC")
    LiveData<List<BusEntity>> observeBusesByRoute(String routeId);

    @Query("SELECT b.* FROM buses b "
            + "INNER JOIN bus_routes br ON br.busId = b.busId "
            + "WHERE br.routeId = :routeId "
            + "ORDER BY b.usualDepartureMinuteOfDay ASC")
    List<BusEntity> getBusesByRouteSync(String routeId);

    @Query("SELECT * FROM buses WHERE busId = :busId LIMIT 1")
    BusEntity getByIdSync(long busId);

    @Query("SELECT COUNT(*) FROM buses")
    int countSync();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insertBusRoute(BusRouteEntity busRoute);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertBusRoutes(List<BusRouteEntity> busRoutes);

    @Delete
    void deleteBusRoute(BusRouteEntity busRoute);

    @Query("SELECT * FROM bus_routes ORDER BY busId ASC, routeId ASC")
    LiveData<List<BusRouteEntity>> observeAllBusRoutes();

    @Query("SELECT * FROM bus_routes ORDER BY busId ASC, routeId ASC")
    List<BusRouteEntity> getAllBusRoutesSync();

    @Query("SELECT * FROM bus_routes WHERE busId = :busId")
    List<BusRouteEntity> getRouteLinksForBusSync(long busId);

    @Query("SELECT * FROM bus_routes WHERE routeId = :routeId")
    List<BusRouteEntity> getBusLinksForRouteSync(String routeId);
}
