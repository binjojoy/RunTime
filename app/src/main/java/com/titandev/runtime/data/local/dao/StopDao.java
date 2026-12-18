package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.titandev.runtime.data.local.entity.StopEntity;

import java.util.List;

@Dao
public interface StopDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(StopEntity stop);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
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
}
