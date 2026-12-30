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

    @Query("SELECT COUNT(*) FROM stops WHERE hasCoordinates = 1")
    int countMappedSync();
}
