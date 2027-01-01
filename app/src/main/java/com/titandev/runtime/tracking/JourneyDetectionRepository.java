package com.titandev.runtime.tracking;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.dao.JourneySuggestionDao;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyDetectionEngine;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.ServiceClass;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Local repository for opt-in automatic bus-journey suggestions. All methods perform database
 * work synchronously and must be called from a background executor.
 */
public final class JourneyDetectionRepository {

    private static final String TAG = "JourneyDetection";

    /**
     * In-memory summary of the most recent raw classifier evaluation (not persisted). Exposed for
     * developer diagnostics only so the latest reason/confidence can be inspected.
     */
    public static final class LastEvaluation {
        public final long timestampMillis;
        public final boolean accepted;
        @NonNull
        public final String reason;
        @Nullable
        public final String routeId;
        public final double confidence;
        public final int sampleCount;
        public final long inVehicleDurationMillis;

        public LastEvaluation(
                long timestampMillis,
                boolean accepted,
                @NonNull String reason,
                @Nullable String routeId,
                double confidence,
                int sampleCount,
                long inVehicleDurationMillis) {
            this.timestampMillis = timestampMillis;
            this.accepted = accepted;
            this.reason = reason;
            this.routeId = routeId;
            this.confidence = confidence;
            this.sampleCount = sampleCount;
            this.inVehicleDurationMillis = inVehicleDurationMillis;
        }
    }

    @Nullable
    private static volatile LastEvaluation lastEvaluation;

    @Nullable
    public static LastEvaluation getLastEvaluation() {
        return lastEvaluation;
    }

    private JourneyDetectionRepository() {
    }

    @Nullable
    public static JourneySuggestionEntity evaluateAndStore(
            @NonNull Context context,
            @NonNull JourneyDetectionSessionStore.Session session) {
        AppDatabase db = database(context);
        long endMillis = session.inVehicleExitMillis > 0L
                ? session.inVehicleExitMillis : session.startedAtMillis;
        List<JourneyDetectionSessionStore.Sample> sessionSamples = session.samples != null
                ? session.samples
                : new ArrayList<JourneyDetectionSessionStore.Sample>();
        if (!sessionSamples.isEmpty()) {
            JourneyDetectionSessionStore.Sample last =
                    sessionSamples.get(sessionSamples.size() - 1);
            if (last != null && last.timestampMillis > endMillis) {
                endMillis = last.timestampMillis;
            }
        }
        long inVehicleDurationMillis = Math.max(0L, endMillis - session.inVehicleEnterMillis);

        List<JourneyDetectionEngine.Fix> fixes = new ArrayList<>(sessionSamples.size());
        for (JourneyDetectionSessionStore.Sample sample : sessionSamples) {
            if (sample == null) {
                continue;
            }
            fixes.add(new JourneyDetectionEngine.Fix(
                    sample.timestampMillis,
                    sample.latitude,
                    sample.longitude,
                    sample.accuracyMeters));
        }
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                fixes,
                session.inVehicleEnterMillis > 0L,
                inVehicleDurationMillis,
                session.walkingMillis,
                session.stillDetected);

        List<JourneyDetectionEngine.Route> routeInputs = loadRouteInputs(db);
        JourneyDetectionEngine.Result result =
                JourneyDetectionEngine.detect(evidence, routeInputs);
        JourneyDetectionEngine.Suggestion evaluatedSuggestion = result.suggestion;
        lastEvaluation = new LastEvaluation(
                System.currentTimeMillis(),
                result.accepted && evaluatedSuggestion != null,
                result.reason != null ? result.reason.name() : "NONE",
                evaluatedSuggestion != null ? evaluatedSuggestion.routeId : null,
                evaluatedSuggestion != null ? evaluatedSuggestion.confidence : 0.0,
                sessionSamples.size(),
                inVehicleDurationMillis);
        if (!result.accepted || result.suggestion == null) {
            Log.d(TAG, "Detection rejected: " + result.reason);
            return null;
        }

        JourneyDetectionEngine.Suggestion candidate = result.suggestion;
        JourneySuggestionEntity entity = new JourneySuggestionEntity(
                candidate.routeId,
                candidate.originStopId,
                candidate.destinationStopId,
                candidate.startMillis,
                candidate.endMillis,
                candidate.movingSec,
                candidate.avgSpeedKmh,
                candidate.maxSpeedKmh,
                candidate.confidence,
                candidate.onRouteFraction,
                candidate.sampleCount,
                JourneySuggestionEntity.STATUS_PENDING,
                System.currentTimeMillis(),
                null);
        JourneySuggestionDao dao = db.journeySuggestionDao();
        final long[] insertedId = {-1L};
        db.runInTransaction(() -> {
            long id = dao.insert(entity);
            insertedId[0] = id;
            if (id > 0L) {
                dao.supersedeOtherPending(JourneySuggestionEntity.STATUS_DISMISSED, id);
            }
        });
        if (insertedId[0] <= 0L) {
            return null;
        }
        entity.suggestionId = insertedId[0];
        Log.d(TAG, "Suggestion created for route " + candidate.routeId
                + " confidence=" + candidate.confidence);
        return entity;
    }

    public static boolean confirmSuggestion(@NonNull Context context, long suggestionId) {
        AppDatabase db = database(context);
        JourneySuggestionDao suggestionDao = db.journeySuggestionDao();
        JourneySuggestionEntity suggestion = suggestionDao.getByIdSync(suggestionId);
        if (suggestion == null
                || !JourneySuggestionEntity.STATUS_PENDING.equals(suggestion.status)) {
            return false;
        }
        RouteEntity route = db.routeDao().getRouteByIdSync(suggestion.routeId);
        StopEntity origin = db.stopDao().getByIdSync(suggestion.originStopId);
        StopEntity destination = db.stopDao().getByIdSync(suggestion.destinationStopId);
        if (route == null || origin == null || destination == null) {
            return false;
        }
        List<BusEntity> buses = db.busDao().getBusesByRouteSync(suggestion.routeId);
        BusEntity linkedBus = null;
        if (buses != null && buses.size() == 1 && buses.get(0) != null) {
            linkedBus = buses.get(0);
        }
        final BusEntity bus = linkedBus;
        final long busId = bus != null ? bus.busId : 0L;
        final Operator operator = bus != null ? bus.operator : Operator.OTHER;
        final ServiceClass serviceClass = bus != null ? bus.serviceClass : ServiceClass.ORD;
        final boolean manualEntry = bus == null;
        final boolean startsAtRouteOrigin = route.originStopId != null
                && route.originStopId.equals(suggestion.originStopId);
        int dayOfWeek = Instant.ofEpochMilli(suggestion.detectedStartMillis)
                .atZone(ZoneId.systemDefault())
                .getDayOfWeek()
                .getValue();

        final boolean[] confirmed = {false};
        db.runInTransaction(() -> {
            JourneySuggestionEntity current = suggestionDao.getByIdSync(suggestionId);
            if (current == null
                    || !JourneySuggestionEntity.STATUS_PENDING.equals(current.status)) {
                return;
            }
            TripEntity trip = new TripEntity(
                    route.routeId,
                    bus != null ? Long.valueOf(busId) : null,
                    operator,
                    serviceClass,
                    suggestion.originStopId,
                    suggestion.destinationStopId,
                    route.originStopId,
                    suggestion.originStopId,
                    JourneyStatus.COMPLETED,
                    suggestion.detectedStartMillis,
                    suggestion.detectedStartMillis,
                    suggestion.detectedStartMillis,
                    startsAtRouteOrigin ? suggestion.detectedStartMillis : null,
                    null,
                    suggestion.detectedEndMillis,
                    null,
                    null,
                    null,
                    suggestion.detectedEndMillis,
                    null,
                    EtaEstimateSource.UNAVAILABLE,
                    0.0,
                    dayOfWeek,
                    suggestion.movingSec,
                    0L,
                    0L,
                    suggestion.avgSpeedKmh,
                    suggestion.maxSpeedKmh,
                    route.mapBaselineDurationSec,
                    manualEntry,
                    false);
            long tripId = db.tripDao().insert(trip);
            if (tripId <= 0L) {
                return;
            }
            current.status = JourneySuggestionEntity.STATUS_CONFIRMED;
            current.confirmedTripId = tripId;
            suggestionDao.update(current);
            confirmed[0] = true;
        });
        return confirmed[0];
    }

    public static boolean rejectSuggestion(@NonNull Context context, long suggestionId) {
        return resolveSuggestion(context, suggestionId, JourneySuggestionEntity.STATUS_REJECTED);
    }

    public static boolean dismissSuggestion(@NonNull Context context, long suggestionId) {
        return resolveSuggestion(context, suggestionId, JourneySuggestionEntity.STATUS_DISMISSED);
    }

    private static boolean resolveSuggestion(
            @NonNull Context context,
            long suggestionId,
            @NonNull String status) {
        JourneySuggestionDao dao = database(context).journeySuggestionDao();
        JourneySuggestionEntity suggestion = dao.getByIdSync(suggestionId);
        if (suggestion == null
                || !JourneySuggestionEntity.STATUS_PENDING.equals(suggestion.status)) {
            return false;
        }
        suggestion.status = status;
        dao.update(suggestion);
        return true;
    }

    public static void deleteAllSuggestions(@NonNull Context context) {
        database(context).journeySuggestionDao().deleteAllSync();
    }

    @NonNull
    private static List<JourneyDetectionEngine.Route> loadRouteInputs(@NonNull AppDatabase db) {
        List<RouteEntity> routes = db.routeDao().getAllRoutesSync();
        List<JourneyDetectionEngine.Route> inputs = new ArrayList<>();
        if (routes == null || routes.isEmpty()) {
            return inputs;
        }
        List<StopEntity> allStops = db.stopDao().getAllStopsSync();
        Map<String, StopEntity> stopMap = new HashMap<>();
        if (allStops != null) {
            for (StopEntity stop : allStops) {
                if (stop != null) {
                    stopMap.put(stop.stopId, stop);
                }
            }
        }
        for (RouteEntity route : routes) {
            if (route == null) {
                continue;
            }
            List<RouteStopEntity> routeStops = db.routeDao().getRouteStopsSync(route.routeId);
            if (routeStops == null || routeStops.size() < 2) {
                continue;
            }
            List<JourneyDetectionEngine.Stop> stops = new ArrayList<>();
            for (RouteStopEntity routeStop : routeStops) {
                if (routeStop == null) {
                    continue;
                }
                StopEntity stop = stopMap.get(routeStop.stopId);
                if (stop == null) {
                    continue;
                }
                stops.add(new JourneyDetectionEngine.Stop(
                        stop.stopId,
                        stop.stopName,
                        stop.stopCode,
                        stop.hasCoordinates,
                        stop.latitude,
                        stop.longitude,
                        routeStop.distanceFromOriginKm,
                        stop.coordinateStatus));
            }
            if (stops.size() < 2) {
                continue;
            }
            List<LatLngPoint> polyline = PolylineCodec.decode(route.routePolylineEncoded);
            inputs.add(new JourneyDetectionEngine.Route(
                    route.routeId,
                    route.routeName,
                    polyline,
                    stops));
        }
        return inputs;
    }

    @NonNull
    private static AppDatabase database(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        if (appContext instanceof RunTimeApplication) {
            return ((RunTimeApplication) appContext).getDatabase();
        }
        return AppDatabase.getInstance(appContext);
    }
}
