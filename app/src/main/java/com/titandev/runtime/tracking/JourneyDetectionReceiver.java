package com.titandev.runtime.tracking;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.os.SystemClock;

import androidx.annotation.NonNull;

import com.google.android.gms.location.ActivityTransition;
import com.google.android.gms.location.ActivityTransitionEvent;
import com.google.android.gms.location.ActivityTransitionResult;
import com.google.android.gms.location.DetectedActivity;
import com.google.android.gms.location.LocationResult;
import com.titandev.runtime.data.local.AppPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Receives opt-in activity transitions, low-frequency location checks and the session timeout.
 * Location checks exist only while an in-vehicle detection window is active.
 */
public class JourneyDetectionReceiver extends BroadcastReceiver {

    public static final String ACTION_ACTIVITY_TRANSITION =
            "com.titandev.runtime.action.ACTIVITY_TRANSITION";
    public static final String ACTION_DETECTION_LOCATION =
            "com.titandev.runtime.action.DETECTION_LOCATION";
    public static final String ACTION_DETECTION_TIMEOUT =
            "com.titandev.runtime.action.DETECTION_TIMEOUT";
    public static final String EXTRA_SESSION_STARTED_AT =
            "com.titandev.runtime.extra.DETECTION_SESSION_STARTED_AT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        Context appContext = context.getApplicationContext();
        AppPreferences prefs = new AppPreferences(appContext);
        if (!prefs.isAutoDetectionEnabled()
                || !JourneyDetectionManager.hasDetectionPermissions(appContext)
                || !JourneyDetectionManager.isTransitionRegistrationValid(appContext)) {
            JourneyDetectionManager.syncOnStartup(appContext);
            JourneyDetectionManager.stopLocationChecks(appContext);
            JourneyDetectionManager.cancelTimeout(appContext);
            JourneyDetectionSessionStore.clear(appContext);
            return;
        }
        String action = intent.getAction();
        if (ACTION_ACTIVITY_TRANSITION.equals(action)) {
            handleActivityTransitions(appContext, intent);
        } else if (ACTION_DETECTION_LOCATION.equals(action)) {
            handleLocationResult(appContext, intent);
        } else if (ACTION_DETECTION_TIMEOUT.equals(action)) {
            handleTimeout(
                    appContext,
                    intent.getLongExtra(EXTRA_SESSION_STARTED_AT, 0L));
        }
    }

    private void handleActivityTransitions(
            @NonNull Context appContext,
            @NonNull Intent intent) {
        if (!ActivityTransitionResult.hasResult(intent)) {
            return;
        }
        ActivityTransitionResult result = ActivityTransitionResult.extractResult(intent);
        if (result == null || result.getTransitionEvents() == null) {
            return;
        }
        List<ActivityTransitionEvent> events =
                new ArrayList<>(result.getTransitionEvents());
        Collections.sort(events, Comparator.comparingLong(
                ActivityTransitionEvent::getElapsedRealTimeNanos));

        long nowWall = System.currentTimeMillis();
        long nowElapsedNanos = SystemClock.elapsedRealtimeNanos();
        JourneyDetectionSessionStore.Session session =
                JourneyDetectionSessionStore.load(appContext);
        JourneyDetectionSessionStore.Session toEvaluate = null;
        boolean sessionChanged = false;

        for (ActivityTransitionEvent event : events) {
            if (event == null) {
                continue;
            }
            long eventElapsedNanos = event.getElapsedRealTimeNanos();
            long eventTimeMillis;
            if (eventElapsedNanos <= 0L) {
                eventTimeMillis = nowWall;
            } else {
                long ageNanos = Math.max(0L, nowElapsedNanos - eventElapsedNanos);
                eventTimeMillis = nowWall - ageNanos / 1_000_000L;
                if (eventTimeMillis <= 0L) {
                    eventTimeMillis = nowWall;
                }
            }
            int activityType = event.getActivityType();
            boolean entering = event.getTransitionType()
                    == ActivityTransition.ACTIVITY_TRANSITION_ENTER;
            if (activityType == DetectedActivity.IN_VEHICLE) {
                if (entering) {
                    if (JourneyDetectionEventPolicy.shouldStartInVehicleSession(session)) {
                        session = JourneyDetectionManager.startSession(
                                appContext, eventTimeMillis);
                        sessionChanged = true;
                        JourneyDetectionManager.scheduleSessionTimeout(
                                appContext,
                                eventTimeMillis + JourneyDetectionManager.MAX_SESSION_MILLIS,
                                session.startedAtMillis);
                        if (nowWall - eventTimeMillis
                                < JourneyDetectionManager.MAX_SESSION_MILLIS) {
                            JourneyDetectionManager.requestLocationChecks(appContext);
                            if (JourneyDetectionSessionStore.load(appContext) == null) {
                                // A synchronous location registration failure aborted the window.
                                session = null;
                                sessionChanged = false;
                            }
                        }
                    }
                } else if (session != null
                        && !JourneyDetectionEventPolicy.shouldIgnoreInVehicleExit(
                        session, eventTimeMillis)) {
                    long exitTime = Math.max(eventTimeMillis, session.inVehicleEnterMillis);
                    JourneyDetectionSessionStore.closeOpenWalking(session, exitTime);
                    session.inVehicleExitMillis = exitTime;
                    toEvaluate = session;
                    session = null;
                    sessionChanged = true;
                }
            } else if (session != null
                    && !JourneyDetectionEventPolicy.shouldIgnoreActivityEventForSession(
                    session, eventTimeMillis)) {
                long eventTime = Math.max(eventTimeMillis, session.inVehicleEnterMillis);
                if (activityType == DetectedActivity.WALKING) {
                    if (entering) {
                        JourneyDetectionSessionStore.markWalkingEnter(session, eventTime);
                    } else {
                        JourneyDetectionSessionStore.markWalkingExit(session, eventTime);
                    }
                    sessionChanged = true;
                } else if (activityType == DetectedActivity.STILL && entering) {
                    session.stillDetected = true;
                    sessionChanged = true;
                }
            }
        }

        if (session != null
                && nowWall - session.startedAtMillis >= JourneyDetectionManager.MAX_SESSION_MILLIS) {
            long cappedEnd = Math.min(
                    nowWall, session.startedAtMillis + JourneyDetectionManager.MAX_SESSION_MILLIS);
            JourneyDetectionSessionStore.closeOpenWalking(session, cappedEnd);
            if (session.inVehicleExitMillis <= 0L) {
                session.inVehicleExitMillis = Math.max(
                        session.inVehicleEnterMillis, cappedEnd);
            }
            toEvaluate = session;
            session = null;
            sessionChanged = false;
        }

        if (session != null && sessionChanged) {
            JourneyDetectionManager.saveSession(appContext, session);
        }
        if (toEvaluate != null) {
            final PendingResult pendingResult = goAsync();
            JourneyDetectionManager.finishAndEvaluateSession(
                    appContext, toEvaluate, pendingResult::finish);
        }
    }

    private void handleLocationResult(
            @NonNull Context appContext,
            @NonNull Intent intent) {
        if (!LocationResult.hasResult(intent)) {
            return;
        }
        LocationResult result = LocationResult.extractResult(intent);
        if (result == null) {
            return;
        }
        JourneyDetectionSessionStore.Session session =
                JourneyDetectionSessionStore.load(appContext);
        if (session == null) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean changed = false;
        List<Location> locations = result.getLocations();
        if (locations != null) {
            for (Location location : locations) {
                if (location == null) {
                    continue;
                }
                long timestamp = location.getTime();
                if (timestamp <= 0L) {
                    timestamp = now;
                }
                double accuracy = location.hasAccuracy()
                        ? location.getAccuracy() : 9999.0;
                if (JourneyDetectionSessionStore.appendSample(
                        session,
                        timestamp,
                        location.getLatitude(),
                        location.getLongitude(),
                        accuracy)) {
                    changed = true;
                }
            }
        }
        if (now - session.startedAtMillis >= JourneyDetectionManager.MAX_SESSION_MILLIS) {
            long cappedEnd = Math.min(
                    now, session.startedAtMillis + JourneyDetectionManager.MAX_SESSION_MILLIS);
            JourneyDetectionSessionStore.closeOpenWalking(session, cappedEnd);
            if (session.inVehicleExitMillis <= 0L) {
                session.inVehicleExitMillis = Math.max(
                        session.inVehicleEnterMillis, cappedEnd);
            }
            final PendingResult pendingResult = goAsync();
            JourneyDetectionManager.finishAndEvaluateSession(
                    appContext, session, pendingResult::finish);
            return;
        }
        if (changed) {
            JourneyDetectionSessionStore.save(appContext, session);
        }
    }

    private void handleTimeout(@NonNull Context appContext, long expectedSessionStartedAtMillis) {
        JourneyDetectionSessionStore.Session session =
                JourneyDetectionSessionStore.load(appContext);
        if (!JourneyDetectionEventPolicy.isTimeoutForSession(
                session, expectedSessionStartedAtMillis)) {
            return;
        }
        long now = System.currentTimeMillis();
        long cappedEnd = Math.min(
                now, session.startedAtMillis + JourneyDetectionManager.MAX_SESSION_MILLIS);
        JourneyDetectionSessionStore.closeOpenWalking(session, cappedEnd);
        if (session.inVehicleExitMillis <= 0L) {
            session.inVehicleExitMillis = Math.max(session.inVehicleEnterMillis, cappedEnd);
        }
        final PendingResult pendingResult = goAsync();
        JourneyDetectionManager.finishAndEvaluateSession(
                appContext, session, pendingResult::finish);
    }
}
