package com.titandev.runtime.tracking;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

import java.util.ArrayList;
import java.util.List;

/**
 * Short-lived local store for the currently active in-vehicle detection window.
 *
 * <p>Only a bounded number of low-frequency fixes captured during an in-vehicle window is kept,
 * and the transient session is cleared as soon as the window ends, is disabled, or its data is
 * deleted. It is not a movement-history log.</p>
 */
public final class JourneyDetectionSessionStore {

    public static final int MAX_SAMPLES = 180;

    private static final String PREFS_NAME = "runtime_journey_detection_session";
    private static final String KEY_ACTIVE_SESSION = "active_session";

    private static final Gson GSON = new Gson();

    private JourneyDetectionSessionStore() {
    }

    public static final class Sample {
        public long timestampMillis;
        public double latitude;
        public double longitude;
        public double accuracyMeters;

        public Sample() {
        }

        public Sample(long timestampMillis, double latitude, double longitude, double accuracyMeters) {
            this.timestampMillis = timestampMillis;
            this.latitude = latitude;
            this.longitude = longitude;
            this.accuracyMeters = accuracyMeters;
        }
    }

    public static final class Session {
        public long startedAtMillis;
        public long inVehicleEnterMillis;
        public long inVehicleExitMillis;
        public long walkingMillis;
        public long walkingSinceMillis;
        public boolean walkingDetected;
        public boolean stillDetected;
        public List<Sample> samples = new ArrayList<>();
    }

    @NonNull
    public static synchronized Session startSession(@NonNull Context context, long nowMillis) {
        Session session = new Session();
        session.startedAtMillis = nowMillis;
        session.inVehicleEnterMillis = nowMillis;
        save(context, session);
        return session;
    }

    @Nullable
    public static synchronized Session load(@NonNull Context context) {
        SharedPreferences prefs = prefs(context);
        String json = prefs.getString(KEY_ACTIVE_SESSION, null);
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            Session session = GSON.fromJson(json, Session.class);
            if (session == null) {
                return null;
            }
            if (session.samples == null) {
                session.samples = new ArrayList<>();
            }
            return session;
        } catch (JsonSyntaxException | IllegalStateException e) {
            prefs.edit().remove(KEY_ACTIVE_SESSION).apply();
            return null;
        }
    }

    public static synchronized void save(@NonNull Context context, @NonNull Session session) {
        prefs(context).edit().putString(KEY_ACTIVE_SESSION, GSON.toJson(session)).apply();
    }

    public static synchronized void clear(@NonNull Context context) {
        prefs(context).edit().remove(KEY_ACTIVE_SESSION).apply();
    }

    public static synchronized boolean hasActiveSession(@NonNull Context context) {
        return load(context) != null;
    }

    public static boolean appendSample(
            @NonNull Session session,
            long timestampMillis,
            double latitude,
            double longitude,
            double accuracyMeters) {
        if (session.samples == null) {
            session.samples = new ArrayList<>();
        }
        if (session.samples.size() >= MAX_SAMPLES) {
            return false;
        }
        if (timestampMillis <= 0L) {
            return false;
        }
        if (session.startedAtMillis > 0L && timestampMillis < session.startedAtMillis) {
            return false;
        }
        if (Double.isNaN(latitude) || Double.isNaN(longitude)
                || latitude < -90.0 || latitude > 90.0
                || longitude < -180.0 || longitude > 180.0) {
            return false;
        }
        double safeAccuracy = Double.isNaN(accuracyMeters) || accuracyMeters <= 0.0
                ? 9999.0 : accuracyMeters;
        if (!session.samples.isEmpty()) {
            Sample previous = session.samples.get(session.samples.size() - 1);
            if (previous != null && timestampMillis <= previous.timestampMillis) {
                return false;
            }
        }
        session.samples.add(new Sample(timestampMillis, latitude, longitude, safeAccuracy));
        return true;
    }

    public static void markWalkingEnter(@NonNull Session session, long nowMillis) {
        session.walkingDetected = true;
        if (session.walkingSinceMillis <= 0L) {
            session.walkingSinceMillis = nowMillis;
        }
    }

    public static void markWalkingExit(@NonNull Session session, long nowMillis) {
        if (session.walkingSinceMillis > 0L && nowMillis > session.walkingSinceMillis) {
            session.walkingMillis += nowMillis - session.walkingSinceMillis;
        }
        session.walkingSinceMillis = 0L;
    }

    public static void closeOpenWalking(@NonNull Session session, long nowMillis) {
        if (session.walkingSinceMillis > 0L && nowMillis > session.walkingSinceMillis) {
            session.walkingMillis += nowMillis - session.walkingSinceMillis;
        }
        session.walkingSinceMillis = 0L;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
