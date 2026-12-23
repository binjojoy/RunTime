package com.titandev.runtime.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;
import com.titandev.runtime.data.local.model.JourneySuggestionRow;

import java.util.List;

@Dao
public interface JourneySuggestionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(JourneySuggestionEntity suggestion);

    @Update
    void update(JourneySuggestionEntity suggestion);

    @Delete
    void delete(JourneySuggestionEntity suggestion);

    @Query("SELECT s.*, r.routeName AS routeName, "
            + "so.stopName AS originStopName, so.stopCode AS originStopCode, "
            + "sd.stopName AS destinationStopName, sd.stopCode AS destinationStopCode "
            + "FROM journey_suggestions s "
            + "LEFT JOIN routes r ON r.routeId = s.routeId "
            + "LEFT JOIN stops so ON so.stopId = s.originStopId "
            + "LEFT JOIN stops sd ON sd.stopId = s.destinationStopId "
            + "WHERE s.status = 'PENDING' "
            + "ORDER BY s.createdAtMillis DESC")
    LiveData<List<JourneySuggestionRow>> observePendingSuggestionRows();

    @Query("SELECT * FROM journey_suggestions WHERE status = 'PENDING' "
            + "ORDER BY createdAtMillis DESC")
    List<JourneySuggestionEntity> getPendingSync();

    @Query("SELECT * FROM journey_suggestions WHERE suggestionId = :suggestionId LIMIT 1")
    JourneySuggestionEntity getByIdSync(long suggestionId);

    @Query("UPDATE journey_suggestions SET confirmedTripId = NULL WHERE confirmedTripId = :tripId")
    int clearConfirmedTripReference(long tripId);

    @Query("UPDATE journey_suggestions SET status = :status "
            + "WHERE status = 'PENDING' AND suggestionId != :keepSuggestionId")
    void supersedeOtherPending(String status, long keepSuggestionId);

    @Query("DELETE FROM journey_suggestions")
    void deleteAllSync();

    @Query("SELECT COUNT(*) FROM journey_suggestions")
    int countSync();

    @Query("SELECT COUNT(*) FROM journey_suggestions WHERE status = 'PENDING'")
    int countPendingSync();
}
