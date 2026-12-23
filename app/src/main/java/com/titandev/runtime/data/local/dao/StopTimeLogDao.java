package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;

import java.util.List;

@Dao
public interface StopTimeLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(StopTimeLogEntity log);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<StopTimeLogEntity> logs);

    @Update
    void update(StopTimeLogEntity log);

    @Query("SELECT * FROM stop_time_logs WHERE tripId = :tripId ORDER BY actualReachMillis ASC, predictedReachMillis ASC")
    LiveData<List<StopTimeLogEntity>> observeLogsForTrip(long tripId);

    @Query("SELECT * FROM stop_time_logs WHERE tripId = :tripId ORDER BY actualReachMillis ASC, predictedReachMillis ASC")
    List<StopTimeLogEntity> getLogsForTripSync(long tripId);

    @Query("SELECT * FROM stop_time_logs WHERE tripId = :tripId AND stopId = :stopId "
            + "ORDER BY logId ASC LIMIT 1")
    StopTimeLogEntity getLogForTripStopSync(long tripId, String stopId);

    @Query("SELECT * FROM stop_time_logs WHERE logId = :logId LIMIT 1")
    StopTimeLogEntity getByIdSync(long logId);

    @Query("DELETE FROM stop_time_logs WHERE tripId = :tripId")
    int deleteLogsForTrip(long tripId);

    @Query("SELECT l.*, "
            + "COALESCE(l.stopNameSnapshot, s.stopName) AS stopName, "
            + "COALESCE(l.stopCodeSnapshot, s.stopCode) AS stopCode, "
            + "COALESCE(l.stopTypeSnapshot, s.stopType) AS stopType "
            + "FROM stop_time_logs l "
            + "LEFT JOIN stops s ON s.stopId = l.stopId "
            + "WHERE l.tripId = :tripId "
            + "ORDER BY l.actualReachMillis ASC, l.predictedReachMillis ASC")
    List<StopTimeLogRow> getLogRowsForTripSync(long tripId);

    @Query("SELECT * FROM stop_time_logs WHERE stopId = :stopId")
    List<StopTimeLogEntity> getLogsForStopSync(String stopId);

    @Query("SELECT COUNT(*) FROM stop_time_logs WHERE stopId = :stopId")
    int countLogsForStopSync(String stopId);

    @Query("SELECT COUNT(*) FROM stop_time_logs")
    int countAllSync();
}
