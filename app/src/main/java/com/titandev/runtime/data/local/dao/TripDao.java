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

    @Query("DELETE FROM trips WHERE tripId = :tripId")
    int deleteById(long tripId);

    @Query("SELECT * FROM trips ORDER BY requestedAtMillis DESC")
    LiveData<List<TripEntity>> observeAllTrips();

    @Query("SELECT * FROM trips ORDER BY requestedAtMillis DESC")
    List<TripEntity> getAllTripsSync();

    @Query("SELECT * FROM trips WHERE routeId = :routeId ORDER BY requestedAtMillis DESC")
    LiveData<List<TripEntity>> observeTripsByRoute(String routeId);

    @Query("SELECT * FROM trips WHERE routeId = :routeId AND serviceClass = :serviceClass ORDER BY requestedAtMillis DESC")
    List<TripEntity> getTripsByRouteAndClassSync(String routeId, ServiceClass serviceClass);

    /**
     * Completed journeys for ETA learning. Synthetic developer test data and manual entries
     * (which have no validated tracked timing) are excluded.
     */
    @Query("SELECT * FROM trips WHERE routeId = :routeId "
            + "AND journeyStatus = 'COMPLETED' AND actualCompletionMillis IS NOT NULL "
            + "AND journeyOutcome = 'DESTINATION_REACHED' "
            + "AND isSyntheticDebugData = 0 AND isManualEntry = 0 "
            + "ORDER BY requestedAtMillis DESC LIMIT :limit")
    List<TripEntity> getCompletedTripsByRouteSync(String routeId, int limit);

    /**
     * Completed, non-manual, non-synthetic trips observed on this device, used to display
     * schedule evidence. A trip only contributes when it has an observed origin departure and
     * at least one valid non-inferred, non-manual stop log within the departure-to-completion
     * window (mirroring the exclusions used for historical ETA samples).
     */
    @Query("SELECT t.* FROM trips t WHERE t.journeyStatus = 'COMPLETED' "
            + "AND t.journeyOutcome = 'DESTINATION_REACHED' "
            + "AND t.actualCompletionMillis IS NOT NULL "
            + "AND t.observedOriginDepartureMillis IS NOT NULL "
            + "AND t.observedOriginDepartureMillis > 0 "
            + "AND t.observedOriginDepartureMillis < t.actualCompletionMillis "
            + "AND t.isSyntheticDebugData = 0 AND t.isManualEntry = 0 "
            + "AND EXISTS (SELECT 1 FROM stop_time_logs l WHERE l.tripId = t.tripId "
            + "AND l.stopId IS NOT NULL AND TRIM(l.stopId) != '' "
            + "AND l.isPassageInferred = 0 AND l.isManuallyEdited = 0 "
            + "AND (l.timingSource IS NULL OR UPPER(l.timingSource) "
            + "NOT IN ('INFERRED_PASSAGE', 'MANUAL')) "
            + "AND l.actualReachMillis > 0 "
            + "AND l.actualReachMillis >= t.observedOriginDepartureMillis "
            + "AND l.actualReachMillis <= t.actualCompletionMillis "
            + "AND (l.actualLeaveMillis <= 0 OR (l.actualLeaveMillis >= l.actualReachMillis "
            + "AND l.actualLeaveMillis <= t.actualCompletionMillis))) "
            + "ORDER BY t.actualCompletionMillis DESC")
    LiveData<List<TripEntity>> observeCompletedTripsForSchedule();

    /**
     * Synchronous twin of {@link #observeCompletedTripsForSchedule()} for screens that load a
     * local snapshot off the main thread (Search Results). Applies exactly the same completed,
     * non-manual, non-synthetic, observed-departure and observed in-window stop-log rules so
     * every schedule surface evaluates the same evidence set.
     */
    @Query("SELECT t.* FROM trips t WHERE t.journeyStatus = 'COMPLETED' "
            + "AND t.journeyOutcome = 'DESTINATION_REACHED' "
            + "AND t.actualCompletionMillis IS NOT NULL "
            + "AND t.observedOriginDepartureMillis IS NOT NULL "
            + "AND t.observedOriginDepartureMillis > 0 "
            + "AND t.observedOriginDepartureMillis < t.actualCompletionMillis "
            + "AND t.isSyntheticDebugData = 0 AND t.isManualEntry = 0 "
            + "AND EXISTS (SELECT 1 FROM stop_time_logs l WHERE l.tripId = t.tripId "
            + "AND l.stopId IS NOT NULL AND TRIM(l.stopId) != '' "
            + "AND l.isPassageInferred = 0 AND l.isManuallyEdited = 0 "
            + "AND (l.timingSource IS NULL OR UPPER(l.timingSource) "
            + "NOT IN ('INFERRED_PASSAGE', 'MANUAL')) "
            + "AND l.actualReachMillis > 0 "
            + "AND l.actualReachMillis >= t.observedOriginDepartureMillis "
            + "AND l.actualReachMillis <= t.actualCompletionMillis "
            + "AND (l.actualLeaveMillis <= 0 OR (l.actualLeaveMillis >= l.actualReachMillis "
            + "AND l.actualLeaveMillis <= t.actualCompletionMillis))) "
            + "ORDER BY t.actualCompletionMillis DESC")
    List<TripEntity> getCompletedTripsForScheduleSync();

    @Query("SELECT t.*, r.routeName AS routeName, b.displayName AS busDisplayName, "
            + "so.stopName AS originStopName, so.stopCode AS originStopCode, "
            + "sd.stopName AS destinationStopName, sd.stopCode AS destinationStopCode, "
            + "sa.stopName AS alightingStopName, sa.stopCode AS alightingStopCode "
            + "FROM trips t "
            + "LEFT JOIN routes r ON r.routeId = t.routeId "
            + "LEFT JOIN buses b ON b.busId = t.busId "
            + "LEFT JOIN stops so ON so.stopId = t.startStopId "
            + "LEFT JOIN stops sd ON sd.stopId = t.endStopId "
            + "LEFT JOIN stops sa ON sa.stopId = t.alightingStopId "
            + "WHERE t.journeyStatus = 'COMPLETED' AND t.actualCompletionMillis IS NOT NULL "
            + "AND t.isSyntheticDebugData = 0 "
            + "ORDER BY t.actualCompletionMillis DESC")
    LiveData<List<TripHistoryRow>> observeCompletedTripHistory();

    @Query("SELECT * FROM trips WHERE tripId = :tripId LIMIT 1")
    TripEntity getByIdSync(long tripId);

    @Query("SELECT * FROM trips WHERE journeyStatus IN "
            + "('PENDING_LOCATION_VERIFICATION', 'WAITING_AT_ORIGIN', "
            + "'WAITING_FOR_DEPARTURE', 'ACTIVE', 'PAUSED') "
            + "ORDER BY requestedAtMillis DESC")
    List<TripEntity> getRecoverableTripsSync();

    @Query("DELETE FROM trips WHERE isSyntheticDebugData = 1")
    void deleteSyntheticDebugTrips();

    @Query("SELECT COUNT(*) FROM trips")
    int countSync();

    @Query("SELECT COUNT(*) FROM trips WHERE isSyntheticDebugData = 1")
    int countSyntheticDebugTripsSync();

    /**
     * Live count of completed local journey history rows (same criteria as History):
     * completed with a completion timestamp, excluding synthetic debug trips.
     */
    @Query("SELECT COUNT(*) FROM trips WHERE journeyStatus = 'COMPLETED' "
            + "AND actualCompletionMillis IS NOT NULL AND isSyntheticDebugData = 0")
    LiveData<Integer> observeCompletedJourneyCount();

    @Query("SELECT COUNT(*) FROM trips WHERE journeyStatus = 'COMPLETED' "
            + "AND actualCompletionMillis IS NOT NULL AND isSyntheticDebugData = 0")
    int countCompletedJourneysSync();

    @Query("SELECT COUNT(*) FROM trips WHERE startStopId = :stopId OR endStopId = :stopId "
            + "OR routeOriginStopId = :stopId OR boardingStopId = :stopId "
            + "OR alightingStopId = :stopId")
    int countTripsReferencingStop(String stopId);

    /**
     * Counts every trip row referencing the route regardless of journey status, outcome or
     * synthetic/manual flags. Used to protect all historical trips from route-deletion cascade.
     */
    @Query("SELECT COUNT(*) FROM trips WHERE routeId = :routeId")
    int countTripsByRouteIdSync(String routeId);
}
