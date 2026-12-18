package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.domain.ServiceClass;

import java.util.List;

@Dao
public interface TripDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(TripEntity trip);

    @Update
    void update(TripEntity trip);

    @Delete
    void delete(TripEntity trip);

    @Query("SELECT * FROM trips ORDER BY startTimeMillis DESC")
    LiveData<List<TripEntity>> observeAllTrips();

    @Query("SELECT * FROM trips ORDER BY startTimeMillis DESC")
    List<TripEntity> getAllTripsSync();

    @Query("SELECT * FROM trips WHERE routeId = :routeId ORDER BY startTimeMillis DESC")
    LiveData<List<TripEntity>> observeTripsByRoute(String routeId);

    @Query("SELECT * FROM trips WHERE routeId = :routeId AND serviceClass = :serviceClass ORDER BY startTimeMillis DESC")
    List<TripEntity> getTripsByRouteAndClassSync(String routeId, ServiceClass serviceClass);

    @Query("SELECT * FROM trips WHERE routeId = :routeId AND endTimeMillis > startTimeMillis "
            + "ORDER BY startTimeMillis DESC LIMIT :limit")
    List<TripEntity> getCompletedTripsByRouteSync(String routeId, int limit);

    @Query("SELECT t.*, r.routeName AS routeName, b.displayName AS busDisplayName, "
            + "so.stopName AS originStopName, so.stopCode AS originStopCode, "
            + "sd.stopName AS destinationStopName, sd.stopCode AS destinationStopCode "
            + "FROM trips t "
            + "LEFT JOIN routes r ON r.routeId = t.routeId "
            + "LEFT JOIN buses b ON b.busId = t.busId "
            + "LEFT JOIN stops so ON so.stopId = t.startStopId "
            + "LEFT JOIN stops sd ON sd.stopId = t.endStopId "
            + "WHERE t.endTimeMillis > t.startTimeMillis "
            + "ORDER BY t.startTimeMillis DESC")
    LiveData<List<TripHistoryRow>> observeCompletedTripHistory();

    @Query("SELECT * FROM trips WHERE tripId = :tripId LIMIT 1")
    TripEntity getByIdSync(long tripId);

    @Query("DELETE FROM trips WHERE isSyntheticDebugData = 1")
    void deleteSyntheticDebugTrips();

    @Query("SELECT COUNT(*) FROM trips")
    int countSync();
}
