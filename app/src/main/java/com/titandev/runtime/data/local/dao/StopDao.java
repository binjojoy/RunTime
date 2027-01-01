package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Update;
import androidx.room.Upsert;

import com.titandev.runtime.data.local.entity.StopEntity;

import java.util.List;

@Dao
public interface StopDao {

    @Upsert
    void upsert(StopEntity stop);

    @Upsert
    void upsertAll(List<StopEntity> stops);

    @Update
    void update(StopEntity stop);

    @Query("SELECT * FROM stops ORDER BY stopName ASC")
    LiveData<List<StopEntity>> observeAllStops();

    @Query("SELECT * FROM stops ORDER BY stopName ASC")
    List<StopEntity> getAllStopsSync();

    @Query("SELECT * FROM stops WHERE stopId = :stopId LIMIT 1")
    StopEntity getByIdSync(String stopId);

    @Query("SELECT * FROM stops WHERE stopName LIKE '%' || :query || '%' OR stopCode LIKE '%' || :query || '%' ORDER BY stopName ASC")
    List<StopEntity> searchSync(String query);

    @Query("SELECT COUNT(*) FROM stops")
    int countSync();

    @Query("SELECT COUNT(*) FROM stops WHERE hasCoordinates = 1"
            + " AND latitude BETWEEN -90.0 AND 90.0"
            + " AND longitude BETWEEN -180.0 AND 180.0"
            + " AND NOT (ABS(latitude) < 0.000000001 AND ABS(longitude) < 0.000000001)"
            + " AND (coordinateStatus IS NULL OR TRIM(coordinateStatus) = ''"
            + " OR LOWER(TRIM(coordinateStatus)) NOT IN ('unresolved', 'invalid_coordinates',"
            + " 'route_geometry_conflict', 'location_conflict', 'manual_confirmation_required'))")
    int countMappedSync();
}
