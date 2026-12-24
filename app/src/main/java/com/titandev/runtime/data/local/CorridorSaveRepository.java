package com.titandev.runtime.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional corridor save helper shared by new-route creation and saved-route editing.
 *
 * <p>Safety rules:</p>
 * <ul>
 *   <li>Only the edited route's {@code route_stops} rows are replaced; the parent
 *       {@link RouteEntity} row is inserted/updated in place so trips, bus links and other
 *       routes keep their identifiers.</li>
 *   <li>Global {@link StopEntity} rows are never deleted. Removing a stop from a route only
 *       removes its {@code route_stops} row; historical trips and logs keep their stop row.</li>
 *   <li>When an edited stop is shared with another route or referenced by trips/logs, the edit
 *       is written as a new stop row for this route so other routes and history keep the old
 *       stop unchanged.</li>
 *   <li>PASSING_STOP codes are normalized to {@code null} before persistence.</li>
 * </ul>
 */
public final class CorridorSaveRepository {

    private CorridorSaveRepository() {
    }

    public static final class StopDraft {
        @NonNull public final String stopId;
        @NonNull public final String stopName;
        @Nullable public final String stopCode;
        @NonNull public final StopType stopType;
        public final boolean isFareStage;
        public final double latitude;
        public final double longitude;
        public final boolean hasCoordinates;
        @NonNull public final String coordinateStatus;
        @NonNull public final String source;
        public final double distanceFromOriginKm;
        public final long mapBaselineOffsetSec;

        public StopDraft(
                @NonNull String stopId,
                @NonNull String stopName,
                @Nullable String stopCode,
                @NonNull StopType stopType,
                boolean isFareStage,
                double latitude,
                double longitude,
                boolean hasCoordinates,
                @NonNull String coordinateStatus,
                @NonNull String source,
                double distanceFromOriginKm,
                long mapBaselineOffsetSec) {
            this.stopId = stopId;
            this.stopName = stopName;
            this.stopCode = stopCode;
            this.stopType = stopType;
            this.isFareStage = isFareStage;
            this.latitude = latitude;
            this.longitude = longitude;
            this.hasCoordinates = hasCoordinates;
            this.coordinateStatus = coordinateStatus;
            this.source = source;
            this.distanceFromOriginKm = distanceFromOriginKm;
            this.mapBaselineOffsetSec = mapBaselineOffsetSec;
        }
    }

    public static final class SaveRequest {
        @NonNull public final String routeId;
        @NonNull public final String routeName;
        @NonNull public final String polylineEncoded;
        public final double totalDistanceKm;
        public final long carBaselineDurationSec;
        @NonNull public final String mapProviderSource;
        public final long lastSyncedMillis;
        @NonNull public final List<StopDraft> stops;
        @Nullable public final BusEntity newBus;

        public SaveRequest(
                @NonNull String routeId,
                @NonNull String routeName,
                @NonNull String polylineEncoded,
                double totalDistanceKm,
                long carBaselineDurationSec,
                @NonNull String mapProviderSource,
                long lastSyncedMillis,
                @NonNull List<StopDraft> stops,
                @Nullable BusEntity newBus) {
            this.routeId = routeId;
            this.routeName = routeName;
            this.polylineEncoded = polylineEncoded;
            this.totalDistanceKm = totalDistanceKm;
            this.carBaselineDurationSec = carBaselineDurationSec;
            this.mapProviderSource = mapProviderSource;
            this.lastSyncedMillis = lastSyncedMillis;
            this.stops = stops;
            this.newBus = newBus;
        }
    }

    public static final class SaveResult {
        @NonNull public final String routeId;
        public final int stopCount;
        public final int clonedStopCount;

        public SaveResult(@NonNull String routeId, int stopCount, int clonedStopCount) {
            this.routeId = routeId;
            this.stopCount = stopCount;
            this.clonedStopCount = clonedStopCount;
        }
    }

    /**
     * Thrown when an edit targets a route that an active/recoverable trip or recovery session
     * still uses. Callers surface an explanation and leave all persisted rows unchanged.
     */
    public static final class RouteInUseException extends IllegalStateException {
        public RouteInUseException(@NonNull String message) {
            super(message);
        }
    }

    public enum DeleteResult {
        DELETED,
        MISSING,
        ROUTE_IN_USE,
        ROUTE_HAS_HISTORY
    }

    @NonNull
    public static SaveResult save(@NonNull AppDatabase database, @NonNull SaveRequest request) {
        return saveInternal(null, database, request);
    }

    /**
     * Saves a new route or edits an existing route. Editing is rejected while any active,
     * paused, waiting or recoverable trip/session still uses {@code request.routeId}.
     */
    @NonNull
    public static SaveResult save(
            @Nullable Context context,
            @NonNull AppDatabase database,
            @NonNull SaveRequest request) {
        return saveInternal(context, database, request);
    }

    @NonNull
    private static SaveResult saveInternal(
            @Nullable Context context,
            @NonNull AppDatabase database,
            @NonNull SaveRequest request) {
        if (request.stops.size() < 2) {
            throw new IllegalArgumentException("A route needs at least two stops.");
        }
        validateUniqueStops(request.stops);

        final SaveResult[] resultHolder = new SaveResult[1];
        database.runInTransaction(() -> {
            if (RouteUsageGuard.isRouteInUse(context, database, request.routeId)) {
                throw new RouteInUseException(
                        "Route is in use by an active or recoverable journey.");
            }
            List<StopEntity> stopsToWrite = new ArrayList<>();
            Map<String, String> finalStopIds = new HashMap<>();
            int clonedStopCount = 0;

            for (StopDraft draft : request.stops) {
                String stopId = draft.stopId.trim();
                if (stopId.isEmpty()) {
                    throw new IllegalArgumentException("Stop id is missing.");
                }
                StopEntity existing = database.stopDao().getByIdSync(stopId);
                StopEntity desired = buildStopEntity(draft, stopId, existing);
                if (existing == null) {
                    stopsToWrite.add(desired);
                    finalStopIds.put(stopId, stopId);
                } else if (sameStopData(existing, desired)) {
                    finalStopIds.put(stopId, stopId);
                } else if (isStopReferencedElsewhere(database, stopId, request.routeId)) {
                    String cloneId = generateUnusedStopId(database);
                    StopEntity clone = buildStopEntity(draft, cloneId, existing);
                    stopsToWrite.add(clone);
                    finalStopIds.put(stopId, cloneId);
                    clonedStopCount++;
                } else {
                    stopsToWrite.add(desired);
                    finalStopIds.put(stopId, stopId);
                }
            }

            List<RouteStopEntity> routeStops = new ArrayList<>(request.stops.size());
            for (int index = 0; index < request.stops.size(); index++) {
                StopDraft draft = request.stops.get(index);
                String finalStopId = finalStopIds.get(draft.stopId.trim());
                if (finalStopId == null) {
                    throw new IllegalStateException("Stop mapping failed for " + draft.stopId);
                }
                double distanceKm = Double.isFinite(draft.distanceFromOriginKm)
                        ? Math.max(0.0, draft.distanceFromOriginKm) : 0.0;
                routeStops.add(new RouteStopEntity(
                        request.routeId,
                        finalStopId,
                        index,
                        distanceKm,
                        Math.max(0L, draft.mapBaselineOffsetSec),
                        draft.stopType != StopType.PASSING_STOP
                ));
            }

            RouteStopEntity first = routeStops.get(0);
            RouteStopEntity last = routeStops.get(routeStops.size() - 1);
            double totalDistanceKm = Double.isFinite(request.totalDistanceKm)
                    ? Math.max(0.0, request.totalDistanceKm) : 0.0;
            RouteEntity routeEntity = new RouteEntity(
                    request.routeId,
                    request.routeName,
                    first.stopId,
                    last.stopId,
                    totalDistanceKm,
                    Math.max(0L, request.carBaselineDurationSec),
                    request.polylineEncoded,
                    request.mapProviderSource,
                    request.lastSyncedMillis
            );

            // Foreign-key order: stops first, route second, join rows third, bus last.
            if (!stopsToWrite.isEmpty()) {
                database.stopDao().upsertAll(stopsToWrite);
            }
            database.routeDao().upsertRoute(routeEntity);
            database.routeDao().deleteRouteStopsByRouteId(request.routeId);
            database.routeDao().upsertRouteStops(routeStops);
            if (request.newBus != null) {
                long newBusId = database.busDao().insert(request.newBus);
                database.busDao().insertBusRoute(new BusRouteEntity(newBusId, request.routeId));
            }
            resultHolder[0] = new SaveResult(request.routeId, routeStops.size(), clonedStopCount);
        });
        if (resultHolder[0] == null) {
            throw new IllegalStateException("Corridor save did not complete.");
        }
        return resultHolder[0];
    }

    /**
     * Deletes a saved route only when no active/recoverable trip or pending recovery snapshot
     * uses it and no historical trip row references it. Any completed, cancelled or interrupted
     * trip is preserved unchanged; stops remain shared global rows and are never deleted here.
     */
    @NonNull
    public static DeleteResult deleteRoute(
            @Nullable Context context,
            @NonNull AppDatabase database,
            @Nullable String routeId) {
        String safeRouteId = routeId == null ? "" : routeId.trim();
        if (safeRouteId.isEmpty()) {
            return DeleteResult.MISSING;
        }
        final DeleteResult[] resultHolder = {DeleteResult.MISSING};
        database.runInTransaction(() -> {
            RouteEntity route = database.routeDao().getRouteByIdSync(safeRouteId);
            if (route == null) {
                resultHolder[0] = DeleteResult.MISSING;
                return;
            }
            if (RouteUsageGuard.isRouteInUse(context, database, safeRouteId)) {
                resultHolder[0] = DeleteResult.ROUTE_IN_USE;
                return;
            }
            if (database.tripDao().countTripsByRouteIdSync(safeRouteId) > 0) {
                resultHolder[0] = DeleteResult.ROUTE_HAS_HISTORY;
                return;
            }
            database.routeDao().deleteRoute(route);
            resultHolder[0] = DeleteResult.DELETED;
        });
        return resultHolder[0];
    }

    @NonNull
    private static StopEntity buildStopEntity(@NonNull StopDraft draft,
                                              @NonNull String stopId,
                                              @Nullable StopEntity existing) {
        String code = StopCodeRules.normalizeCode(draft.stopCode, draft.stopType);
        String coordinateStatus = draft.coordinateStatus != null ? draft.coordinateStatus.trim() : "";
        if (coordinateStatus.isEmpty()
                || (!draft.hasCoordinates && "mapped_bus_stop".equals(coordinateStatus))) {
            coordinateStatus = draft.hasCoordinates ? "mapped_bus_stop" : "unresolved";
        }
        int defaultDwellSec;
        if (existing != null && existing.stopType == draft.stopType && existing.defaultDwellSec > 0) {
            defaultDwellSec = existing.defaultDwellSec;
        } else {
            defaultDwellSec = defaultDwellForType(draft.stopType);
        }
        return new StopEntity(
                stopId,
                draft.stopName.trim(),
                code,
                draft.stopType,
                draft.isFareStage,
                draft.latitude,
                draft.longitude,
                defaultDwellSec,
                existing != null ? existing.knownCellIds : null,
                draft.source != null && !draft.source.trim().isEmpty() ? draft.source : "manual",
                draft.hasCoordinates,
                coordinateStatus
        );
    }

    private static boolean sameStopData(@NonNull StopEntity existing, @NonNull StopEntity desired) {
        String existingCode = StopCodeRules.normalizeCode(existing.stopCode, existing.stopType);
        String desiredCode = StopCodeRules.normalizeCode(desired.stopCode, desired.stopType);
        return existing.stopName.equals(desired.stopName)
                && equalsNullable(existingCode, desiredCode)
                && existing.stopType == desired.stopType
                && existing.isFareStage == desired.isFareStage
                && Double.compare(existing.latitude, desired.latitude) == 0
                && Double.compare(existing.longitude, desired.longitude) == 0
                && existing.hasCoordinates == desired.hasCoordinates
                && existing.coordinateStatus.equals(desired.coordinateStatus)
                && existing.source.equals(desired.source);
    }

    private static boolean equalsNullable(@Nullable String first, @Nullable String second) {
        return first == null ? second == null : first.equals(second);
    }

    private static boolean isStopReferencedElsewhere(@NonNull AppDatabase database,
                                                     @NonNull String stopId,
                                                     @NonNull String routeId) {
        return database.routeDao().countRouteStopReferencesExcludingRoute(stopId, routeId) > 0
                || database.routeDao().countRouteEndpointReferencesExcludingRoute(stopId, routeId) > 0
                || database.tripDao().countTripsReferencingStop(stopId) > 0
                || database.stopTimeLogDao().countLogsForStopSync(stopId) > 0;
    }

    private static void validateUniqueStops(@NonNull List<StopDraft> stops) {
        Set<String> seenIds = new HashSet<>();
        for (int index = 0; index < stops.size(); index++) {
            StopDraft draft = stops.get(index);
            String stopId = draft.stopId.trim();
            if (stopId.isEmpty() || !seenIds.add(stopId)) {
                throw new IllegalArgumentException(
                        "Duplicate or missing stop id at position " + index);
            }
            if (draft.stopName.trim().isEmpty()) {
                throw new IllegalArgumentException("Stop name missing at position " + index);
            }
            if (draft.stopType == null) {
                throw new IllegalArgumentException("Stop type missing at position " + index);
            }
            if (draft.hasCoordinates
                    && !ManualStopPlacement.isValidCoordinate(draft.latitude, draft.longitude)) {
                throw new IllegalArgumentException("Invalid coordinates at position " + index);
            }
        }
    }

    @NonNull
    private static String generateUnusedStopId(@NonNull AppDatabase database) {
        for (int attempt = 0; attempt < 8; attempt++) {
            String candidate = "stop_" + UUID.randomUUID();
            if (database.stopDao().getByIdSync(candidate) == null) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not allocate a unique stop id.");
    }

    private static int defaultDwellForType(@NonNull StopType type) {
        switch (type) {
            case STAND:
                return 90;
            case MAJOR_HUB:
                return 45;
            case PASSING_STOP:
            default:
                return 25;
        }
    }
}
