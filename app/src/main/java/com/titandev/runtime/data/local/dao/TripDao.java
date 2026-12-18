package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.titandev.runtime.data.local.entity.TripEntity;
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

    @Query("SELECT * FROM trips WHERE tripId = :tripId LIMIT 1")
    TripEntity getByIdSync(long tripId);

    @Query("DELETE FROM trips WHERE isSyntheticDebugData = 1")
    void deleteSyntheticDebugTrips();

    @Query("SELECT COUNT(*) FROM trips")
    int countSync();
}
