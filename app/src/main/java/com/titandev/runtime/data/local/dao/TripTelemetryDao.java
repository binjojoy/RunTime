package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;

import java.util.List;

@Dao
public interface TripTelemetryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(TripTelemetrySampleEntity sample);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<TripTelemetrySampleEntity> samples);

    @Query("SELECT * FROM trip_telemetry_samples WHERE tripId = :tripId ORDER BY timestampMillis ASC")
    LiveData<List<TripTelemetrySampleEntity>> observeSamplesForTrip(long tripId);

    @Query("SELECT * FROM trip_telemetry_samples WHERE tripId = :tripId ORDER BY timestampMillis ASC")
    List<TripTelemetrySampleEntity> getSamplesForTripSync(long tripId);

    @Query("SELECT COUNT(*) FROM trip_telemetry_samples WHERE tripId = :tripId")
    int countSamplesForTripSync(long tripId);

    @Query("DELETE FROM trip_telemetry_samples WHERE tripId = :tripId")
    void deleteSamplesForTrip(long tripId);

    @Query("SELECT COUNT(*) FROM trip_telemetry_samples")
    int countAllSync();
}
