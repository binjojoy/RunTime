package com.titandev.runtime.tracking;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationAvailability;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.GpsFixFilter;
import com.titandev.runtime.domain.GpsSimulationEngine;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.HistoricalObservationValidator;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.LiveEtaProjection;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.RouteMatcher;
import com.titandev.runtime.domain.RouteSnapper;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.StableSpeedEstimator;
import com.titandev.runtime.domain.StopAlightDecision;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopDetectionSensitivity;
import com.titandev.runtime.domain.StopProgressStatus;
import com.titandev.runtime.domain.TelemetrySampler;
import com.titandev.runtime.domain.TrackingNotificationModel;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TrafficAndHaltAnalyzer;
import com.titandev.runtime.domain.TrafficEvidence;
import com.titandev.runtime.domain.TripArrivalStatus;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.permission.PermissionHelper;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Foreground location service for background live trip recording.
 * Feeds fused GPS fixes into {@link RouteSnapper} and {@link TrafficAndHaltAnalyzer},
 * persists {@link TripEntity} / {@link StopTimeLogEntity} rows on disk I/O, and publishes
 * live snapshots through {@link TrackingSessionStore}.
 */
public class LiveTrackingService extends Service {

    public static final String CHANNEL_ID = "runtime_live_tracking";
    public static final int NOTIFICATION_ID = 4201;

    public static final String ACTION_START = "com.titandev.runtime.action.START_TRACKING";
    public static final String ACTION_PAUSE = "com.titandev.runtime.action.PAUSE_TRACKING";
    public static final String ACTION_RESUME = "com.titandev.runtime.action.RESUME_TRACKING";
    public static final String ACTION_STOP = "com.titandev.runtime.action.STOP_TRACKING";
    public static final String ACTION_CONFIRM_ALIGHT =
            "com.titandev.runtime.action.CONFIRM_ALIGHT";
    public static final String ACTION_STOP_WITHOUT_ALIGHTING =
            "com.titandev.runtime.action.STOP_WITHOUT_ALIGHTING";
    public static final String ACTION_KEEP_TRACKING =
            "com.titandev.runtime.action.KEEP_TRACKING";
    public static final String ACTION_CONFIRM_DEPARTURE =
            "com.titandev.runtime.action.CONFIRM_DEPARTURE";
    public static final String ACTION_CONFIRM_ARRIVAL =
            "com.titandev.runtime.action.CONFIRM_ARRIVAL";
    public static final String ACTION_RESUME_RECOVERY =
            "com.titandev.runtime.action.RESUME_RECOVERY";

    private static final String EXTRA_ROUTE_ID = "extra_route_id";
    private static final String EXTRA_SERVICE_CLASS = "extra_service_class";
    private static final String EXTRA_OPERATOR = "extra_operator";
    private static final String EXTRA_BUS_ID = "extra_bus_id";
    private static final String EXTRA_SIMULATE_GPS = "extra_simulate_gps";
    private static final String EXTRA_ALIGHT_STOP_ID = "extra_alight_stop_id";
    private static final String EXTRA_TRIP_ID = "extra_trip_id";

    /** One-second cadence for determinant synthetic GPS fixes. */
    private static final long SIMULATION_TICK_MS = 1000L;
    private static final double SIMULATION_TICK_SECONDS = SIMULATION_TICK_MS / 1000.0;

    private static final int REQ_CONTENT = 4201;
    private static final int REQ_PAUSE = 4202;
    private static final int REQ_RESUME = 4203;
    private static final int REQ_STOP = 4204;

    private static final long LOCATION_INTERVAL_MS = 3000L;
    private static final long MIN_UPDATE_INTERVAL_MS = 2000L;
    private static final long NOTIFICATION_THROTTLE_MS = 5000L;
    private static final long MAX_LOCATION_GAP_MS = 120_000L;
    private static final long PERMISSION_WATCHDOG_INTERVAL_MS = 5000L;
    private static final long PROGRESS_PERSIST_THROTTLE_MS = 5000L;
    private static final double ACTIVE_SPEED_THRESHOLD_KMH = 8.0;
    private static final int HISTORY_TRIP_LIMIT = 40;

    private enum SessionEnd {
        COMPLETED,
        PARTIAL_ALIGHTED,
        CANCELLED,
        INTERRUPTED
    }

    private AppDatabase db;
    private AppExecutors executors;
    private AppPreferences prefs;
    private FusedLocationProviderClient fusedLocationClient;
    private LocationRequest locationRequest;
    private LocationCallback locationCallback;

    private volatile int sessionGeneration = 0;
    private boolean destroyed = false;
    private boolean sessionInitialized = false;
    private boolean sessionActive = false;
    private boolean paused = false;
    private boolean finalizing = false;
    private boolean simulateGps = false;
    private boolean simulatedTrip = false;
    /** True only while the deterministic synthetic GPS feed is running. */
    private boolean simulationFeedActive = false;
    @Nullable
    private GpsSimulationEngine simulationEngine;
    @Nullable
    private Handler simulationHandler;
    private int simulationGeneration = 0;
    private long simulationLastFixTimestampMillis = 0L;
    @Nullable
    private Runnable simulationRunnable;
    @Nullable
    private Runnable permissionWatchdog;
    private boolean gpsAvailable = true;
    private double lastAcceptedAccuracyMeters = Double.NaN;
    private int lastMatchedStopIndex = -1;
    private double lastMatchedStopDistanceMeters = Double.NaN;

    private boolean stopConfirmationPending = false;
    private boolean pendingAlightCandidate = false;
    private int pendingAlightStopIndex = -1;
    @Nullable
    private String pendingAlightStopId;
    @Nullable
    private String pendingAlightStopName;
    private long pendingStopRequestMillis = 0L;
    /**
     * Pending Stop Trip request held during explicit recovery verification. It is persisted
     * with the interrupted snapshot but is not shown until a fresh fix passes verification and
     * the current stop state is re-evaluated.
     */
    @Nullable
    private PendingStopRecoveryPolicy.PendingRequest recoveredPendingStopRequest;
    @Nullable
    private String recoveredPendingStopRouteId;

    @Nullable
    private String routeId;
    private ServiceClass serviceClass = ServiceClass.ORD;
    private Operator operator = Operator.KSRTC;
    @Nullable
    private Long busId;
    private long tripId = -1L;
    private long requestedAtMillis = 0L;
    private long baselineReferenceMillis = 0L;
    /**
     * Raw OSRM driving baseline duration in seconds (map input, not a bus ETA).
     */
    private long mapBaselineDurationSec = 0L;
    private String routeTitle = "";
    @NonNull
    private JourneyStatus journeyStatus = JourneyStatus.PENDING_LOCATION_VERIFICATION;
    @Nullable
    private JourneyStatus statusBeforePause;
    @Nullable
    private String routeOriginStopId;
    @Nullable
    private String boardingStopId;
    @Nullable
    private Long boardingStandReachedMillis;
    @Nullable
    private Long actualBoardingMillis;
    @Nullable
    private Long observedOriginDepartureMillis;
    @Nullable
    private Long inferredOriginDepartureMillis;
    private long initialBaselineArrivalMillis = 0L;
    private long initialExpectedArrivalMillis = 0L;
    private long livePredictedArrivalMillis = 0L;
    @NonNull
    private EtaEstimateSource predictionSource = EtaEstimateSource.UNAVAILABLE;
    private double predictionConfidence = 0.0;

    private List<LatLngPoint> routePolyline = Collections.emptyList();
    @Nullable
    private BoardingVerifier.RouteGeometry boardingGeometry;
    @Nullable
    private RouteMatcher routeMatcher;
    @Nullable
    private GpsFixFilter gpsFixFilter;
    @NonNull
    private TrackingQuality trackingQuality = TrackingQuality.OK;
    private int consecutiveRejectedFixes = 0;
    private double lastAcceptedBearingDegrees = Double.NaN;
    private double currentDistanceAlongRouteKm = 0.0;
    private double currentProgressFraction = 0.0;
    private double distanceToNextStopMeters = Double.NaN;
    private double lastAcceptedAlongRouteMeters = -1.0;
    private boolean arrivalConfirmationPending = false;
    private long[] actualReachLoggedMillis = new long[0];
    private long[] actualLeaveLoggedMillis = new long[0];
    private boolean[] passageInferred = new boolean[0];
    private long lastLeaveUnexpectedSec = 0L;
    private long lastLeaveStopMillis = 0L;
    @Nullable
    private Location lastAcceptedLocation;
    private final BoardingVerifier.DepartureEvidence departureEvidence =
            new BoardingVerifier.DepartureEvidence();
    private long departureConfirmMinMillis =
            AppPreferences.DEFAULT_DEPARTURE_CONFIRM_SEC * 1000L;
    private int boardingStopIndex = -1;
    @Nullable
    private String sessionNoticeMessage;
    private List<RouteSnapper.StopNode> stopNodes = new ArrayList<>();
    private List<Integer> stopNodeRouteIndices = new ArrayList<>();
    private List<StopEntity> orderedStops = new ArrayList<>();
    private List<RouteStopEntity> orderedRouteStops = new ArrayList<>();
    private int[] expectedDwellSec = new int[0];
    /**
     * Raw map/OSRM driving arrival times at each stop (no service-class scaling or dwell).
     */
    private long[] baselineReachMillis = new long[0];
    /**
     * Raw map-baseline leave times at each stop (raw baseline arrival plus expected stop dwell).
     */
    private long[] baselineLeaveMillis = new long[0];

    /**
     * Initial service-class expected arrival times at each stop (scaled running + dwell).
     */
    private long[] predictedReachMillis = new long[0];
    private long[] predictedLeaveMillis = new long[0];
    private final TelemetrySampler telemetrySampler = new TelemetrySampler();
    private final StableSpeedEstimator stableSpeedEstimator = new StableSpeedEstimator();
    private List<EtaPredictionEngine.HistoricalStopSample> historicalSamples =
            Collections.emptyList();
    private long lastProgressPersistElapsedMillis = 0L;

    @Nullable
    private TrafficAndHaltAnalyzer analyzer;
    private double stopRadiusMeters = AppPreferences.DEFAULT_STOP_RADIUS_METERS;
    private long stationaryWarningSec = AppPreferences.DEFAULT_STATIONARY_WARNING_SEC;

    private boolean locationUpdatesRequested = false;
    @Nullable
    private Location previousLocation;
    private long lastTickElapsedMillis = 0L;
    private double lastReportedSpeedKmh = 0.0;
    private double topSpeedKmh = 0.0;
    private double totalDistanceMeters = 0.0;
    private double lastProgressFraction = 0.0;
    private boolean lastOffRoute = false;

    private int insideStopIndex = -1;
    private int lastReachedStopIndex = -1;
    private int currentStopIndex = 0;
    private long lastLeaveMovingSec = 0L;
    private long lastLeaveTrafficSec = 0L;
    private HaltReason lastObservedHaltAtStop = HaltReason.NONE;
    @Nullable
    private StopLogHandle activeStopLog;

    @Nullable
    private TrackingSessionStore.LiveSnapshot lastSnapshot;
    private long lastNotificationElapsedMillis = 0L;

    /** True while the current service session was explicitly resumed by the user. */
    private boolean recoverySession = false;
    /** True while a resumed session is still loading its saved trip/route corridor. */
    private boolean recoveryLoadPending = false;
    /**
     * Restored live status retained while the trip row remains INTERRUPTED until the first
     * fresh fix is accepted and route continuity is confirmed.
     */
    @Nullable
    private JourneyStatus recoveryLiveStatus;
    /** True while the first post-restart fix still has to pass fresh/route/direction checks. */
    private boolean resumeVerificationPending = false;
    @Nullable
    private RecoveryResumeVerifier resumeVerifier;
    private boolean resumeHasPersistedAnchor = false;

    private static final class StopLogHandle {
        long logId = -1L;
        int stopIndex;
        StopTimeLogEntity entity;
    }

    // ---------------------------------------------------------------------
    // Intent builders
    // ---------------------------------------------------------------------

    public static Intent buildStartIntent(
            @NonNull Context context,
            @NonNull String routeId,
            @NonNull ServiceClass serviceClass,
            @NonNull Operator operator,
            @Nullable Long busId) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_ROUTE_ID, routeId);
        intent.putExtra(EXTRA_SERVICE_CLASS, serviceClass.name());
        intent.putExtra(EXTRA_OPERATOR, operator.name());
        if (busId != null) {
            intent.putExtra(EXTRA_BUS_ID, busId);
        }
        return intent;
    }

    /**
     * Explicit developer GPS simulation start. The service generates synthetic fixes along the
     * saved route polyline instead of reading the device GPS, and flags the trip as synthetic.
     */
    public static Intent buildSimulationIntent(
            @NonNull Context context,
            @NonNull String routeId,
            @NonNull ServiceClass serviceClass,
            @NonNull Operator operator,
            @Nullable Long busId) {
        Intent intent = buildStartIntent(context, routeId, serviceClass, operator, busId);
        intent.putExtra(EXTRA_SIMULATE_GPS, true);
        return intent;
    }

    public static Intent buildPauseResumeIntent(@NonNull Context context, boolean pause) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(pause ? ACTION_PAUSE : ACTION_RESUME);
        return intent;
    }

    public static Intent buildStopIntent(@NonNull Context context) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_STOP);
        return intent;
    }

    public static Intent buildStopIntent(@NonNull Context context, @Nullable String routeId) {
        Intent intent = buildStopIntent(context);
        if (routeId != null) {
            intent.putExtra(EXTRA_ROUTE_ID, routeId);
        }
        return intent;
    }

    public static Intent buildConfirmAlightIntent(
            @NonNull Context context, @NonNull String stopId) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_CONFIRM_ALIGHT);
        intent.putExtra(EXTRA_ALIGHT_STOP_ID, stopId);
        return intent;
    }

    public static Intent buildStopWithoutAlightingIntent(@NonNull Context context) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_STOP_WITHOUT_ALIGHTING);
        return intent;
    }

    public static Intent buildKeepTrackingIntent(@NonNull Context context) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_KEEP_TRACKING);
        return intent;
    }

    public static Intent buildConfirmDepartureIntent(@NonNull Context context) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_CONFIRM_DEPARTURE);
        return intent;
    }

    public static Intent buildConfirmArrivalIntent(@NonNull Context context) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_CONFIRM_ARRIVAL);
        return intent;
    }

    /**
     * Explicit user-initiated recovery resume. This never auto-restarts location collection;
     * the service still requires a fresh accepted fix before restoring progress.
     */
    public static Intent buildResumeRecoveryIntent(
            @NonNull Context context, long tripId) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_RESUME_RECOVERY);
        intent.putExtra(EXTRA_TRIP_ID, tripId);
        return intent;
    }

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        RunTimeApplication app = (RunTimeApplication) getApplication();
        db = app.getDatabase();
        executors = app.getExecutors();
        prefs = app.getPreferences();

        createNotificationChannel();

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        locationRequest = new LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY, LOCATION_INTERVAL_MS)
                .setMinUpdateIntervalMillis(MIN_UPDATE_INTERVAL_MS)
                .setMinUpdateDistanceMeters(0f)
                .build();
        simulationHandler = new Handler(Looper.getMainLooper());
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                if (simulateGps) {
                    return;
                }
                if (!ensureLocationPermissionForTracking()) {
                    return;
                }
                Location last = locationResult.getLastLocation();
                if (last != null) {
                    handleLocation(last);
                }
            }

            @Override
            public void onLocationAvailability(@NonNull LocationAvailability locationAvailability) {
                if (simulateGps) {
                    return;
                }
                handleLocationAvailability(locationAvailability.isLocationAvailable());
            }
        };
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            if (!sessionInitialized) {
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_RESUME_RECOVERY.equals(action)) {
            handleResumeRecovery(intent);
        } else if (ACTION_START.equals(action)) {
            handleStart(intent);
        } else if (ACTION_PAUSE.equals(action)) {
            if (!sessionInitialized) {
                stopSelf();
            } else {
                handlePauseResume(true);
            }
        } else if (ACTION_RESUME.equals(action)) {
            if (!sessionInitialized) {
                stopSelf();
            } else {
                handlePauseResume(false);
            }
        } else if (ACTION_STOP.equals(action)) {
            handleStop(intent);
        } else if (ACTION_CONFIRM_ALIGHT.equals(action)) {
            handleConfirmAlight(intent);
        } else if (ACTION_STOP_WITHOUT_ALIGHTING.equals(action)) {
            handleStopWithoutAlighting();
        } else if (ACTION_KEEP_TRACKING.equals(action)) {
            handleKeepTracking();
        } else if (ACTION_CONFIRM_DEPARTURE.equals(action)) {
            if (!sessionInitialized) {
                stopSelf();
            } else {
                handleManualConfirmDeparture();
            }
        } else if (ACTION_CONFIRM_ARRIVAL.equals(action)) {
            if (!sessionInitialized) {
                stopSelf();
            } else {
                handleManualConfirmArrival();
            }
        } else if (!sessionInitialized) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        stopLocationUpdates();
        stopSimulation();
        if (sessionInitialized && !finalizing) {
            if (recoveryLoadPending) {
                // Process/service death during corridor loading must not overwrite the
                // previously persisted recovery snapshot with an empty/unloaded state.
                recoveryLoadPending = false;
                sessionInitialized = false;
                sessionActive = false;
                recoverySession = false;
                paused = false;
            } else {
                // Service death without an observed arrival is an interruption, never a completed trip.
                finalizeSession(SessionEnd.INTERRUPTED, true);
            }
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------------
    // Start / corridor load
    // ---------------------------------------------------------------------

    private void handleStart(@NonNull Intent intent) {
        if (sessionInitialized) {
            updateNotification(true);
            return;
        }
        String routeIdExtra = intent.getStringExtra(EXTRA_ROUTE_ID);
        if (routeIdExtra == null || routeIdExtra.trim().isEmpty()) {
            // Still honor the startForegroundService contract before stopping.
            try {
                startForegroundCompat(buildNotification(null));
            } catch (SecurityException ignored) {
                // Fall through to stop.
            }
            stopForegroundAndStopSelf();
            return;
        }

        ServiceClass parsedClass = ServiceClass.ORD;
        String classExtra = intent.getStringExtra(EXTRA_SERVICE_CLASS);
        if (classExtra != null) {
            try {
                parsedClass = ServiceClass.valueOf(classExtra);
            } catch (IllegalArgumentException ignored) {
                parsedClass = ServiceClass.ORD;
            }
        }
        Operator parsedOperator = Operator.KSRTC;
        String operatorExtra = intent.getStringExtra(EXTRA_OPERATOR);
        if (operatorExtra != null) {
            try {
                parsedOperator = Operator.valueOf(operatorExtra);
            } catch (IllegalArgumentException ignored) {
                parsedOperator = Operator.KSRTC;
            }
        }
        Long parsedBusId = null;
        if (intent.hasExtra(EXTRA_BUS_ID)) {
            long rawBusId = intent.getLongExtra(EXTRA_BUS_ID, -1L);
            if (rawBusId > 0L) {
                parsedBusId = rawBusId;
            }
        }
        boolean parsedSimulate = intent.getBooleanExtra(EXTRA_SIMULATE_GPS, false);

        resetSessionState();
        simulateGps = parsedSimulate;
        simulatedTrip = parsedSimulate;
        routeId = routeIdExtra.trim();
        serviceClass = parsedClass;
        operator = parsedOperator;
        busId = parsedBusId;
        requestedAtMillis = System.currentTimeMillis();
        baselineReferenceMillis = requestedAtMillis;
        journeyStatus = JourneyStatus.PENDING_LOCATION_VERIFICATION;
        sessionNoticeMessage = null;
        departureConfirmMinMillis = prefs.getDepartureConfirmSec() * 1000L;
        if (departureConfirmMinMillis <= 0L) {
            departureConfirmMinMillis = BoardingVerifier.DEFAULT_SUSTAINED_DEPARTURE_SEC * 1000L;
        }
        departureEvidence.reset();
        stopRadiusMeters = prefs.getEffectiveStopRadiusMeters();
        stationaryWarningSec = prefs.getStationaryWarningSec();
        analyzer = new TrafficAndHaltAnalyzer(stopRadiusMeters, stationaryWarningSec);
        gpsFixFilter = new GpsFixFilter();
        lastTickElapsedMillis = SystemClock.elapsedRealtime();
        lastProgressPersistElapsedMillis = lastTickElapsedMillis;
        sessionInitialized = true;
        sessionActive = false;
        paused = false;
        finalizing = false;

        try {
            startForegroundCompat(buildNotification(null));
        } catch (SecurityException e) {
            sessionInitialized = false;
            stopSelf();
            return;
        }
        lastNotificationElapsedMillis = SystemClock.elapsedRealtime();
        publishSnapshot(false);
        loadCorridorAsync();
    }

    /**
     * Loads corridor geometry and persisted progress for a user-initiated recovery resume.
     * Never inserts a new TripEntity and never marks progress before a fresh fix is verified.
     */
    private void handleResumeRecovery(@NonNull Intent intent) {
        if (sessionInitialized || finalizing || destroyed) {
            // Never hijack or create a second active tracking session.
            return;
        }
        final long targetTripId = intent.getLongExtra(EXTRA_TRIP_ID, -1L);
        if (targetTripId <= 0L) {
            stopSelf();
            return;
        }
        TrackingRecoveryStore.LoadResult load =
                TrackingRecoveryStore.loadPendingRecoveries(this);
        TrackingRecoveryStore.RecoveryState snapshot = null;
        for (TrackingRecoveryStore.RecoveryState state : load.pendingStates) {
            if (state.tripId == targetTripId) {
                snapshot = state;
                break;
            }
        }
        resetSessionState();
        recoverySession = true;
        tripId = targetTripId;
        departureConfirmMinMillis = prefs.getDepartureConfirmSec() * 1000L;
        if (departureConfirmMinMillis <= 0L) {
            departureConfirmMinMillis =
                    BoardingVerifier.DEFAULT_SUSTAINED_DEPARTURE_SEC * 1000L;
        }
        stopRadiusMeters = prefs.getEffectiveStopRadiusMeters();
        stationaryWarningSec = prefs.getStationaryWarningSec();
        analyzer = new TrafficAndHaltAnalyzer(stopRadiusMeters, stationaryWarningSec);
        gpsFixFilter = new GpsFixFilter();
        sessionInitialized = true;
        sessionActive = false;
        paused = false;
        finalizing = false;
        try {
            startForegroundCompat(buildNotification(null));
        } catch (SecurityException e) {
            sessionInitialized = false;
            recoverySession = false;
            stopSelf();
            return;
        }
        lastTickElapsedMillis = SystemClock.elapsedRealtime();
        lastNotificationElapsedMillis = lastTickElapsedMillis;
        recoveryLoadPending = true;
        publishSnapshot(false);
        loadRecoveryCorridorAsync(sessionGeneration, targetTripId, snapshot);
    }

    private static final class RecoveryLoadPayload {
        @Nullable
        TripEntity trip;
        @Nullable
        TrackingRecoveryStore.RecoveryState snapshot;
        @Nullable
        RouteEntity route;
        List<RouteStopEntity> routeStops = Collections.emptyList();
        List<StopEntity> stops = Collections.emptyList();
        List<LatLngPoint> polyline = Collections.emptyList();
        @Nullable
        BoardingVerifier.RouteGeometry geometry;
        List<StopTimeLogEntity> logs = Collections.emptyList();
        List<EtaPredictionEngine.HistoricalStopSample> history = Collections.emptyList();
        TrackingRecoveryPolicy.RestoreMode mode = TrackingRecoveryPolicy.RestoreMode.INVALID;
        boolean routeMissingOrInvalid = true;
    }

    private void loadRecoveryCorridorAsync(
            int generation,
            long targetTripId,
            @Nullable TrackingRecoveryStore.RecoveryState snapshot) {
        executors.diskIO().execute(() -> {
            RecoveryLoadPayload payload = new RecoveryLoadPayload();
            payload.snapshot = snapshot;
            try {
                TripEntity trip = db.tripDao().getByIdSync(targetTripId);
                payload.trip = trip;
                if (trip != null && isRecoverableOrInterrupted(trip.getEffectiveStatus())) {
                    // The trip stays interrupted in the DB until the first fresh fix confirms
                    // continuity. The in-memory original status is preserved for derivation.
                    JourneyStatus originalStatus = trip.getEffectiveStatus();
                    trip.journeyStatus = JourneyStatus.INTERRUPTED;
                    try {
                        db.tripDao().update(trip);
                    } catch (RuntimeException ignored) {
                        // Recovery still validates route geometry before restoring any state.
                    }
                    trip.journeyStatus = originalStatus;
                }
                if (trip != null
                        && isRecoverableOrInterrupted(trip.getEffectiveStatus())
                        && trip.routeId != null
                        && !trip.routeId.trim().isEmpty()) {
                    RouteEntity route = db.routeDao().getRouteByIdSync(trip.routeId);
                    List<RouteStopEntity> routeStops =
                            db.routeDao().getRouteStopsSync(trip.routeId);
                    List<StopEntity> stops = new ArrayList<>();
                    List<BoardingVerifier.StopInput> stopInputs = new ArrayList<>();
                    boolean stopsValid = route != null
                            && route.routeId != null
                            && route.routeId.equals(trip.routeId)
                            && routeStops != null
                            && !routeStops.isEmpty();
                    if (stopsValid) {
                        for (RouteStopEntity rs : routeStops) {
                            StopEntity stop = rs != null && rs.stopId != null
                                    ? db.stopDao().getByIdSync(rs.stopId) : null;
                            if (stop == null || ts(rs.stopId).isEmpty()) {
                                stopsValid = false;
                                break;
                            }
                            stops.add(stop);
                            stopInputs.add(new BoardingVerifier.StopInput(
                                    stop.stopId,
                                    stop.hasCoordinates,
                                    stop.latitude,
                                    stop.longitude,
                                    rs.distanceFromOriginKm,
                                    stop.coordinateStatus));
                        }
                        if (stops.size() != routeStops.size()) {
                            stopsValid = false;
                        }
                    }
                    List<LatLngPoint> polyline = route != null
                            ? PolylineCodec.decode(route.routePolylineEncoded)
                            : Collections.<LatLngPoint>emptyList();
                    BoardingVerifier.RouteGeometry geometry = null;
                    boolean geometryValid = false;
                    if (stopsValid) {
                        geometry = BoardingVerifier.RouteGeometry.of(polyline, stopInputs);
                        geometryValid = geometry.mappedNodes != null
                                && !geometry.mappedNodes.isEmpty();
                        if (geometryValid) {
                            RouteMatcher probe = new RouteMatcher(
                                    polyline, geometry.mappedNodes);
                            geometryValid = probe.getTotalLengthMeters() > 0.0;
                        }
                    }
                    payload.route = route;
                    payload.routeStops = routeStops != null
                            ? new ArrayList<>(routeStops)
                            : Collections.<RouteStopEntity>emptyList();
                    payload.stops = stops;
                    payload.polyline = polyline;
                    payload.geometry = geometry;
                    payload.routeMissingOrInvalid = !stopsValid || !geometryValid;
                    payload.mode = TrackingRecoveryPolicy.determineRestoreMode(
                            snapshot,
                            trip,
                            route != null ? route.routeId : null,
                            stopsValid,
                            geometryValid);
                    List<StopTimeLogEntity> logs =
                            db.stopTimeLogDao().getLogsForTripSync(targetTripId);
                    payload.logs = logs != null
                            ? new ArrayList<>(logs)
                            : Collections.<StopTimeLogEntity>emptyList();
                    payload.history = loadHistoricalSamplesForRoute(trip.routeId);
                } else if (trip != null
                        && isRecoverableOrInterrupted(trip.getEffectiveStatus())
                        && trip.routeId != null
                        && !trip.routeId.trim().isEmpty()) {
                    payload.history = loadHistoricalSamplesForRoute(trip.routeId);
                }
            } catch (RuntimeException ignored) {
                payload.mode = TrackingRecoveryPolicy.RestoreMode.INVALID;
                payload.routeMissingOrInvalid = true;
            }
            executors.mainThread().execute(() -> {
                if (destroyed || generation != sessionGeneration) {
                    return;
                }
                onRecoveryCorridorLoaded(generation, payload);
            });
        });
    }

    @NonNull
    private static String ts(@Nullable String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isRecoverableOrInterrupted(@Nullable JourneyStatus status) {
        return status != null
                && (status.isRecoverable() || status == JourneyStatus.INTERRUPTED);
    }

    private void onRecoveryCorridorLoaded(
            int generation,
            @NonNull RecoveryLoadPayload payload) {
        if (destroyed || generation != sessionGeneration || !sessionInitialized) {
            return;
        }
        recoveryLoadPending = false;
        final TripEntity trip = payload.trip;
        if (trip == null) {
            String notice = getString(R.string.recovery_resume_trip_missing);
            TrackingRecoveryStore.clearPendingStopConfirmation(this, tripId);
            TrackingRecoveryStore.markInterruptedWithNotice(this, tripId, notice);
            finishRecoveryAbortWithoutSession(notice);
            return;
        }
        if (trip.getEffectiveStatus() == JourneyStatus.COMPLETED
                || trip.getEffectiveStatus() == JourneyStatus.CANCELLED) {
            final JourneyStatus terminalStatus = trip.getEffectiveStatus();
            TrackingRecoveryStore.clear(this, trip.tripId);
            recoveryLoadPending = false;
            resumeVerificationPending = false;
            resumeVerifier = null;
            recoveryLiveStatus = null;
            recoverySession = false;
            sessionActive = false;
            sessionInitialized = false;
            paused = false;
            finalizing = true;
            publishFinalSnapshot(0L, 0L, 0L, 0L, 0L, 0.0, 0.0,
                    TripState.WAITING, terminalStatus, null);
            stopForegroundAndStopSelf();
            return;
        }
        if (payload.mode == TrackingRecoveryPolicy.RestoreMode.INVALID
                || payload.route == null
                || payload.geometry == null
                || payload.stops.isEmpty()
                || payload.routeStops.isEmpty()) {
            String notice = payload.routeMissingOrInvalid
                    ? getString(R.string.recovery_resume_route_missing)
                    : getString(R.string.recovery_resume_state_unusable);
            TrackingRecoveryStore.clearPendingStopConfirmation(this, trip.tripId);
            markRecoveryInterruptedNotice(trip, payload.snapshot, notice);
            finishRecoveryAbortWithoutSession(notice);
            return;
        }

        final TrackingRecoveryStore.RecoveryState snapshot = payload.snapshot;
        routeId = trip.routeId;
        serviceClass = trip.serviceClass != null ? trip.serviceClass : ServiceClass.ORD;
        operator = trip.operator != null ? trip.operator : Operator.KSRTC;
        busId = trip.busId;
        requestedAtMillis = trip.requestedAtMillis > 0L
                ? trip.requestedAtMillis : System.currentTimeMillis();
        simulatedTrip = trip.isSyntheticDebugData;
        simulateGps = false;
        mapBaselineDurationSec = payload.route.mapBaselineDurationSec;
        routeTitle = payload.route.routeName != null ? payload.route.routeName : "";
        routePolyline = new ArrayList<>(payload.polyline);
        orderedRouteStops = new ArrayList<>(payload.routeStops);
        orderedStops = new ArrayList<>(payload.stops);
        historicalSamples = payload.history != null
                ? new ArrayList<>(payload.history)
                : Collections.<EtaPredictionEngine.HistoricalStopSample>emptyList();
        boardingGeometry = payload.geometry;
        stopNodes = boardingGeometry.mappedNodes;
        stopNodeRouteIndices = boardingGeometry.mappedRouteIndices;
        routeMatcher = new RouteMatcher(routePolyline, stopNodes);

        int count = Math.min(orderedStops.size(), orderedRouteStops.size());
        expectedDwellSec = new int[count];
        baselineReachMillis = new long[count];
        baselineLeaveMillis = new long[count];
        predictedReachMillis = new long[count];
        predictedLeaveMillis = new long[count];
        ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
        long cumulativeDwellSec = 0L;
        for (int i = 0; i < count; i++) {
            StopEntity stop = orderedStops.get(i);
            RouteStopEntity routeStop = orderedRouteStops.get(i);
            int dwell = profile.expectedDwellSec(
                    stop.stopType, stop.isFareStage, stop.defaultDwellSec);
            expectedDwellSec[i] = dwell;
            boolean isTerminal = (i == 0 || i == count - 1);
            int baselineDwell = isTerminal ? 0 : dwell;
            long scaledRunningSec =
                    profile.computeRunningDurationSec(routeStop.mapBaselineOffsetSec);
            baselineReachMillis[i] = requestedAtMillis
                    + Math.max(0L, routeStop.mapBaselineOffsetSec) * 1000L;
            baselineLeaveMillis[i] = baselineReachMillis[i] + baselineDwell * 1000L;
            long reachMillis = requestedAtMillis
                    + (scaledRunningSec + cumulativeDwellSec) * 1000L;
            predictedReachMillis[i] = reachMillis;
            predictedLeaveMillis[i] = reachMillis + baselineDwell * 1000L;
            cumulativeDwellSec += baselineDwell;
        }

        actualReachLoggedMillis = new long[count];
        actualLeaveLoggedMillis = new long[count];
        passageInferred = new boolean[count];
        applyRestoredStopLogs(payload.logs, count);

        routeOriginStopId = nonEmpty(trip.routeOriginStopId)
                ? trip.routeOriginStopId
                : (nonEmpty(payload.route.originStopId)
                ? payload.route.originStopId : orderedStops.get(0).stopId);

        final boolean fullRestore = payload.mode
                == TrackingRecoveryPolicy.RestoreMode.FULL_RESTORE
                && snapshot != null;
        JourneyStatus restoredStatus = fullRestore
                ? TrackingRecoveryPolicy.resolveRestoreStatus(snapshot, trip)
                : TrackingRecoveryPolicy.deriveWaitingStatus(snapshot, trip);
        if (restoredStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION
                || !restoredStatus.isRecoverable()) {
            restoredStatus = TrackingRecoveryPolicy.deriveWaitingStatus(snapshot, trip);
        }
        if (fullRestore && snapshot.paused && restoredStatus == JourneyStatus.ACTIVE) {
            restoredStatus = JourneyStatus.PAUSED;
        }

        analyzer = new TrafficAndHaltAnalyzer(stopRadiusMeters, stationaryWarningSec);
        boolean analyzerRestored = false;
        if (fullRestore) {
            analyzerRestored = analyzer.restore(buildAnalyzerRestoreState(snapshot));
        }
        if (!analyzerRestored
                && (restoredStatus == JourneyStatus.ACTIVE
                || restoredStatus == JourneyStatus.PAUSED)) {
            // The prior active state could not be reconstructed safely: never pretend
            // movement continued across the process gap. Fall back to explicit waiting.
            analyzer = new TrafficAndHaltAnalyzer(stopRadiusMeters, stationaryWarningSec);
            restoredStatus = TrackingRecoveryPolicy.deriveWaitingStatus(snapshot, trip);
        }

        paused = restoredStatus == JourneyStatus.PAUSED;
        statusBeforePause = paused ? JourneyStatus.ACTIVE : null;
        journeyStatus = restoredStatus;
        recoveryLiveStatus = restoredStatus;

        boardingStopId = fullRestore && nonEmpty(snapshot.boardingStopId)
                ? snapshot.boardingStopId : trip.boardingStopId;
        boardingStandReachedMillis = fullRestore
                ? pickPositive(snapshot.boardingStandReachedMillis,
                trip.boardingStandReachedMillis) : trip.boardingStandReachedMillis;
        actualBoardingMillis = fullRestore
                ? pickPositive(snapshot.actualBoardingMillis, trip.actualBoardingMillis)
                : trip.actualBoardingMillis;
        observedOriginDepartureMillis = fullRestore
                ? pickPositive(snapshot.observedOriginDepartureMillis,
                trip.observedOriginDepartureMillis) : trip.observedOriginDepartureMillis;
        inferredOriginDepartureMillis = fullRestore
                ? pickPositive(snapshot.inferredOriginDepartureMillis,
                trip.inferredOriginDepartureMillis) : trip.inferredOriginDepartureMillis;

        int boardingByStopId = indexOfStop(boardingStopId, count);
        if (boardingByStopId >= 0) {
            boardingStopIndex = boardingByStopId;
        } else if (fullRestore && isValidIndex(snapshot.boardingStopIndex, count)) {
            boardingStopIndex = snapshot.boardingStopIndex;
        } else {
            boardingStopIndex = -1;
        }

        int restoredCurrentStop = fullRestore
                && isValidIndex(snapshot.currentStopIndex, count)
                ? snapshot.currentStopIndex
                : (boardingStopIndex >= 0 ? boardingStopIndex : 0);
        currentStopIndex = restoredCurrentStop;
        lastReachedStopIndex = fullRestore
                && isValidIndex(snapshot.lastReachedStopIndex, count)
                ? snapshot.lastReachedStopIndex : -1;
        for (int i = count - 1; i >= 0; i--) {
            if (i < actualReachLoggedMillis.length && actualReachLoggedMillis[i] > 0L) {
                lastReachedStopIndex = Math.max(lastReachedStopIndex, i);
                break;
            }
        }
        insideStopIndex = fullRestore && isValidIndex(snapshot.insideStopIndex, count)
                ? snapshot.insideStopIndex : -1;
        if (fullRestore) {
            lastObservedHaltAtStop = parseHaltReason(snapshot.lastObservedHaltAtStop);
            lastLeaveMovingSec = Math.max(0L, snapshot.lastLeaveMovingSec);
            lastLeaveTrafficSec = Math.max(0L, snapshot.lastLeaveTrafficSec);
            lastLeaveUnexpectedSec = Math.max(0L, snapshot.lastLeaveUnexpectedSec);
            lastLeaveStopMillis = Math.max(0L, snapshot.lastLeaveStopMillis);
            topSpeedKmh = isFiniteNonNegative(snapshot.topSpeedKmh)
                    ? snapshot.topSpeedKmh : 0.0;
            totalDistanceMeters = isFiniteNonNegative(snapshot.distanceTravelledMeters)
                    ? snapshot.distanceTravelledMeters : 0.0;
            distanceToNextStopMeters = isFiniteNonNegative(snapshot.distanceToNextStopMeters)
                    ? snapshot.distanceToNextStopMeters : Double.NaN;
            lastAcceptedBearingDegrees = Double.isFinite(snapshot.bearingDegrees)
                    ? snapshot.bearingDegrees : Double.NaN;
            trackingQuality = parseTrackingQuality(snapshot.trackingQuality);
        }
        if (insideStopIndex >= 0) {
            activeStopLog = findActiveStopLog(payload.logs, insideStopIndex);
        }

        double totalMeters = routeMatcher.getTotalLengthMeters();
        double anchorMeters = -1.0;
        boolean hasPersistedAnchor = false;
        if (fullRestore) {
            double distanceKmMeters = snapshot.distanceAlongRouteKm * 1000.0;
            if (isFiniteNonNegative(distanceKmMeters)
                    && distanceKmMeters <= totalMeters + 0.5) {
                anchorMeters = distanceKmMeters;
            }
            double lastAlong = snapshot.lastAcceptedAlongRouteMeters;
            if (isFiniteNonNegative(lastAlong)
                    && lastAlong <= totalMeters + 0.5
                    && (lastAlong > 0.0 || anchorMeters <= 0.5)) {
                anchorMeters = lastAlong;
            }
            hasPersistedAnchor = anchorMeters >= 0.0;
        }
        if (anchorMeters < 0.0) {
            double stopAnchor = stopAlongRouteMeters(currentStopIndex);
            anchorMeters = Double.isNaN(stopAnchor) ? 0.0 : stopAnchor;
        }
        anchorMeters = Math.max(0.0, Math.min(totalMeters, anchorMeters));
        routeMatcher.anchorAt(anchorMeters, System.currentTimeMillis());
        syncProgressFromMatcherAnchor();
        currentProgressFraction = totalMeters > 0.0
                ? Math.max(0.0, Math.min(1.0, anchorMeters / totalMeters)) : 0.0;
        lastProgressFraction = currentProgressFraction;

        initialBaselineArrivalMillis = trip.initialBaselineArrivalMillis != null
                ? trip.initialBaselineArrivalMillis
                : (count > 0 ? baselineReachMillis[count - 1] : requestedAtMillis);
        initialExpectedArrivalMillis = trip.initialExpectedArrivalMillis != null
                ? trip.initialExpectedArrivalMillis
                : (count > 0 ? predictedReachMillis[count - 1] : requestedAtMillis);
        livePredictedArrivalMillis = trip.livePredictedArrivalMillis != null
                && trip.livePredictedArrivalMillis > 0L
                ? trip.livePredictedArrivalMillis : initialExpectedArrivalMillis;
        predictionSource = trip.predictionSource != null
                ? trip.predictionSource : EtaEstimateSource.SERVICE_CLASS_BASELINE;
        predictionConfidence = Double.isFinite(trip.predictionConfidence)
                ? Math.max(0.0, Math.min(1.0, trip.predictionConfidence)) : 0.0;

        // The initial baseline stays anchored to the trip request timestamp across restore;
        // only live projected times move as the journey progresses.
        baselineReferenceMillis = requestedAtMillis;

        resumeVerifier = new RecoveryResumeVerifier(
                boardingGeometry, anchorMeters, hasPersistedAnchor);
        resumeHasPersistedAnchor = hasPersistedAnchor;
        resumeVerificationPending = true;
        recoverySession = true;
        sessionActive = true;
        sessionInitialized = true;
        finalizing = false;
        lastReportedSpeedKmh = 0.0;
        lastOffRoute = false;
        gpsAvailable = true;
        lastAcceptedAccuracyMeters = Double.NaN;
        lastMatchedStopIndex = -1;
        lastMatchedStopDistanceMeters = Double.NaN;
        previousLocation = null;
        clearStopConfirmation();
        configureRecoveredPendingStopRequest(snapshot);
        departureEvidence.reset();
        stableSpeedEstimator.clear();
        if (gpsFixFilter != null) {
            gpsFixFilter.reset();
        }
        lastTickElapsedMillis = SystemClock.elapsedRealtime();
        lastProgressPersistElapsedMillis = lastTickElapsedMillis;
        trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
        sessionNoticeMessage = getString(R.string.recovery_resume_waiting_fresh_fix);

        if (!hasFineLocationPermission() || !PermissionHelper.isLocationEnabled(this)) {
            abortResumeRecovery(getString(R.string.recovery_resume_permission_required));
            return;
        }
        // Keep the interrupted row and recovery snapshot until a fresh fix is verified.
        persistRecoveryState(true);
        publishSnapshot(false);
        updateNotification(true);
        requestRecoveryLocationUpdates();
    }

    @Nullable
    private TrafficAndHaltAnalyzer.RestoreState buildAnalyzerRestoreState(
            @NonNull TrackingRecoveryStore.RecoveryState snapshot) {
        TripState current = parseTripState(snapshot.tripState);
        if (current == null || current == TripState.ARRIVED) {
            return null;
        }
        TripState lastMoving = parseTripState(snapshot.lastMovingState);
        if (lastMoving == null || lastMoving == TripState.WAITING
                || lastMoving == TripState.ARRIVED
                || lastMoving == TripState.ARRIVAL_PENDING) {
            lastMoving = TripState.MOVING;
        }
        return new TrafficAndHaltAnalyzer.RestoreState(
                current,
                lastMoving,
                parseHaltReason(snapshot.activeHaltReason),
                Math.max(0L, snapshot.movingSec),
                Math.max(0L, snapshot.dwellSec),
                Math.max(0L, snapshot.trafficSec),
                Math.max(0L, snapshot.unexpectedHaltSec),
                Math.max(0L, snapshot.slowCongestionSec),
                Math.max(0L, snapshot.currentHaltDurationSec),
                Math.max(0L, snapshot.currentStopDwellSec),
                Math.max(0L, snapshot.destinationStationarySec),
                Math.max(0L, snapshot.slowMovingSec),
                snapshot.stationaryWarningActive,
                current == TripState.ARRIVAL_PENDING,
                snapshot.destinationContext);
    }

    private void applyRestoredStopLogs(
            @Nullable List<StopTimeLogEntity> logs, int stopCount) {
        if (logs == null || logs.isEmpty()) {
            return;
        }
        for (StopTimeLogEntity log : logs) {
            if (log == null || log.stopId == null) {
                continue;
            }
            int index = indexOfStop(log.stopId, stopCount);
            if (index < 0) {
                continue;
            }
            if (log.actualReachMillis > 0L
                    && (index >= actualReachLoggedMillis.length
                    || actualReachLoggedMillis[index] <= 0L
                    || log.actualReachMillis < actualReachLoggedMillis[index])) {
                if (index < actualReachLoggedMillis.length) {
                    actualReachLoggedMillis[index] = log.actualReachMillis;
                }
            }
            if (log.actualLeaveMillis > 0L
                    && index < actualLeaveLoggedMillis.length
                    && (actualLeaveLoggedMillis[index] <= 0L
                    || log.actualLeaveMillis > actualLeaveLoggedMillis[index])) {
                actualLeaveLoggedMillis[index] = log.actualLeaveMillis;
            }
            if (log.isPassageInferred && index < passageInferred.length) {
                passageInferred[index] = true;
            }
        }
    }

    @Nullable
    private StopLogHandle findActiveStopLog(
            @Nullable List<StopTimeLogEntity> logs, int insideIndex) {
        if (logs == null || !isValidIndex(insideIndex, orderedStops.size())) {
            return null;
        }
        String stopId = orderedStops.get(insideIndex).stopId;
        for (StopTimeLogEntity log : logs) {
            if (log != null && stopId != null && stopId.equals(log.stopId)
                    && log.actualReachMillis > 0L && log.actualLeaveMillis <= 0L) {
                StopLogHandle handle = new StopLogHandle();
                handle.logId = log.logId;
                handle.stopIndex = insideIndex;
                handle.entity = log;
                return handle;
            }
        }
        return null;
    }

    private int indexOfStop(@Nullable String stopId, int limit) {
        if (stopId == null || stopId.trim().isEmpty()) {
            return -1;
        }
        int max = Math.min(limit, orderedStops.size());
        for (int i = 0; i < max; i++) {
            StopEntity stop = orderedStops.get(i);
            if (stop != null && stopId.equals(stop.stopId)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Persists an honest interruption notice without overwriting previously recorded
     * counters/progress when corridor loading failed before state restoration.
     */
    private void markRecoveryInterruptedNotice(
            @NonNull TripEntity trip,
            @Nullable TrackingRecoveryStore.RecoveryState snapshot,
            @NonNull String notice) {
        TrackingRecoveryStore.RecoveryState existing =
                snapshot != null ? snapshot : TrackingRecoveryStore.loadForTrip(this, trip.tripId);
        if (existing == null) {
            TrackingRecoveryStore.RecoveryState fallback =
                    new TrackingRecoveryStore.RecoveryState();
            fallback.tripId = trip.tripId;
            fallback.routeId = trip.routeId;
            fallback.serviceClass = trip.serviceClass != null ? trip.serviceClass.name() : null;
            fallback.operator = trip.operator != null ? trip.operator.name() : null;
            fallback.busId = trip.busId;
            JourneyStatus tripStatus = trip.getEffectiveStatus();
            fallback.journeyStatus = JourneyStatus.INTERRUPTED.name();
            fallback.liveJourneyStatus = tripStatus.isRecoverable()
                    ? tripStatus.name() : null;
            fallback.requestedAtMillis = trip.requestedAtMillis;
            fallback.noticeMessage = notice;
            TrackingRecoveryStore.saveImmediately(this, fallback);
        } else {
            TrackingRecoveryStore.markInterruptedWithNotice(this, trip.tripId, notice);
        }
        routeId = trip.routeId;
        requestedAtMillis = trip.requestedAtMillis;
        final String noticeSnapshot = notice;
        executors.diskIO().execute(() -> {
            TripEntity current = db.tripDao().getByIdSync(trip.tripId);
            if (current == null) {
                return;
            }
            if (TrackingRecoveryPolicy.applyResolution(
                    current, JourneyStatus.INTERRUPTED)) {
                db.tripDao().update(current);
            }
        });
        journeyStatus = JourneyStatus.INTERRUPTED;
        sessionNoticeMessage = noticeSnapshot;
    }

    /**
     * Stops a recovery attempt that failed before any live session state was restored.
     * Existing recorded trip data is untouched; no stop logs, telemetry or route rows change.
     */
    private void finishRecoveryAbortWithoutSession(@NonNull String notice) {
        if (finalizing && !sessionInitialized) {
            return;
        }
        recoveryLiveStatus = null;
        resumeVerificationPending = false;
        resumeVerifier = null;
        recoverySession = false;
        recoveryLoadPending = false;
        sessionActive = false;
        sessionInitialized = false;
        paused = false;
        finalizing = true;
        sessionNoticeMessage = notice;
        publishFinalSnapshot(0L, 0L, 0L, 0L, 0L, 0.0, 0.0,
                TripState.WAITING, JourneyStatus.INTERRUPTED, notice);
        stopForegroundAndStopSelf();
    }

    /**
     * Aborts a recovery resume after state was restored. The trip stays interrupted with an
     * explanation and only its own pending recovery snapshot is updated; no stop log, telemetry,
     * route, bus or unrelated trip row is modified.
     */
    private void abortResumeRecovery(@NonNull String notice) {
        if (finalizing || destroyed) {
            return;
        }
        JourneyStatus live = recoveryLiveStatus;
        if (live == null || !live.isRecoverable()) {
            live = journeyStatus != null && journeyStatus.isRecoverable()
                    ? journeyStatus : null;
        }
        if (live != null) {
            recoveryLiveStatus = live;
        }
        journeyStatus = JourneyStatus.INTERRUPTED;
        sessionNoticeMessage = notice;
        finalizing = true;
        sessionGeneration++;
        stopLocationUpdates();
        stopSimulation();
        // Persist restored counters/progress with the honest interruption notice.
        persistRecoveryState(true);
        final long targetTripId = tripId;
        final String noticeSnapshot = notice;
        executors.diskIO().execute(() -> {
            TripEntity current = db.tripDao().getByIdSync(targetTripId);
            if (current == null) {
                return;
            }
            if (TrackingRecoveryPolicy.applyResolution(
                    current, JourneyStatus.INTERRUPTED)) {
                db.tripDao().update(current);
            }
        });
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        long movingSec = analysis != null ? analysis.totalMovingSec : 0L;
        long dwellSec = analysis != null ? analysis.totalStopDwellSec : 0L;
        long trafficSec = analysis != null ? analysis.totalTrafficDelaySec : 0L;
        long unexpectedHaltSec = analysis != null ? analysis.getTotalUnexpectedHaltSec() : 0L;
        long slowCongestionSec = analysis != null ? analysis.getTotalSlowCongestionSec() : 0L;
        recoverySession = false;
        recoveryLoadPending = false;
        resumeVerificationPending = false;
        resumeVerifier = null;
        sessionActive = false;
        sessionInitialized = false;
        paused = false;
        publishFinalSnapshot(movingSec, dwellSec, trafficSec,
                unexpectedHaltSec, slowCongestionSec, 0.0, topSpeedKmh,
                TripState.WAITING, JourneyStatus.INTERRUPTED, noticeSnapshot);
        stopForegroundAndStopSelf();
    }

    /**
     * Requests location updates for a resumed session without converting a permission/toggle
     * failure into a cancelled trip.
     */
    private void requestRecoveryLocationUpdates() {
        if (locationUpdatesRequested || simulateGps) {
            return;
        }
        if (!hasFineLocationPermission() || !PermissionHelper.isLocationEnabled(this)) {
            abortResumeRecovery(getString(R.string.recovery_resume_permission_required));
            return;
        }
        try {
            fusedLocationClient.requestLocationUpdates(
                    locationRequest, locationCallback, Looper.getMainLooper());
            locationUpdatesRequested = true;
            startPermissionWatchdog();
        } catch (SecurityException e) {
            abortResumeRecovery(getString(R.string.recovery_resume_permission_required));
        }
    }

    private static boolean isFiniteNonNegative(double value) {
        return Double.isFinite(value) && value >= 0.0;
    }

    private static boolean isValidIndex(int index, int count) {
        return index >= 0 && index < count;
    }

    private static boolean nonEmpty(@Nullable String value) {
        return value != null && !value.trim().isEmpty();
    }

    @Nullable
    private static Long pickPositive(@Nullable Long preferred, @Nullable Long fallback) {
        if (preferred != null && preferred > 0L) {
            return preferred;
        }
        return fallback != null && fallback > 0L ? fallback : null;
    }

    @Nullable
    private static TripState parseTripState(@Nullable String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return TripState.valueOf(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @NonNull
    private static HaltReason parseHaltReason(@Nullable String value) {
        if (value == null || value.trim().isEmpty()) {
            return HaltReason.NONE;
        }
        try {
            return HaltReason.valueOf(value.trim());
        } catch (IllegalArgumentException ignored) {
            return HaltReason.NONE;
        }
    }

    @NonNull
    private static TrackingQuality parseTrackingQuality(@Nullable String value) {
        if (value == null || value.trim().isEmpty()) {
            return TrackingQuality.OK;
        }
        try {
            return TrackingQuality.valueOf(value.trim());
        } catch (IllegalArgumentException ignored) {
            return TrackingQuality.OK;
        }
    }

    private void loadCorridorAsync() {
        final int generation = sessionGeneration;
        final String targetRouteId = routeId;
        if (targetRouteId == null) {
            return;
        }
        final long tripRequestedAt = requestedAtMillis;
        final ServiceClass sc = serviceClass;
        final Operator op = operator;
        final Long busIdForTrip = busId;
        final boolean syntheticTrip = simulatedTrip;

        executors.diskIO().execute(() -> {
            if (generation != sessionGeneration) {
                return;
            }
            RouteEntity route = db.routeDao().getRouteByIdSync(targetRouteId);
            List<RouteStopEntity> routeStops = db.routeDao().getRouteStopsSync(targetRouteId);
            List<StopEntity> stops = new ArrayList<>();
            if (routeStops != null) {
                for (RouteStopEntity rs : routeStops) {
                    StopEntity stop = db.stopDao().getByIdSync(rs.stopId);
                    if (stop != null) {
                        stops.add(stop);
                    }
                }
            }
            boolean valid = route != null
                    && routeStops != null
                    && !routeStops.isEmpty()
                    && stops.size() == routeStops.size();
            long insertedTripId = -1L;
            if (valid && generation == sessionGeneration) {
                int dayOfWeek = Instant.ofEpochMilli(tripRequestedAt)
                        .atZone(ZoneId.systemDefault())
                        .getDayOfWeek()
                        .getValue();
                String startStopId = stops.get(0).stopId;
                String endStopId = stops.get(stops.size() - 1).stopId;
                TripEntity trip = new TripEntity(
                        route.routeId,
                        busIdForTrip,
                        op,
                        sc,
                        startStopId,
                        endStopId,
                        route.originStopId,
                        null,
                        JourneyStatus.PENDING_LOCATION_VERIFICATION,
                        tripRequestedAt,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        EtaEstimateSource.UNAVAILABLE,
                        0.0,
                        dayOfWeek,
                        0L,
                        0L,
                        0L,
                        0.0,
                        0.0,
                        route.mapBaselineDurationSec,
                        false,
                        syntheticTrip
                );
                insertedTripId = db.tripDao().insert(trip);
                if (generation != sessionGeneration) {
                    cancelPendingTripRecord(insertedTripId);
                }
            }
            final boolean corridorValid = valid;
            final long newTripId = insertedTripId;
            final RouteEntity loadedRoute = route;
            final List<RouteStopEntity> loadedRouteStops = routeStops != null
                    ? new ArrayList<>(routeStops) : new ArrayList<>();
            final List<StopEntity> loadedStops = new ArrayList<>(stops);
            final List<EtaPredictionEngine.HistoricalStopSample> loadedHistory =
                    loadHistoricalSamplesForRoute(targetRouteId);

            executors.mainThread().execute(() -> onCorridorLoaded(
                    generation, corridorValid, newTripId, loadedRoute, loadedRouteStops,
                    loadedStops, loadedHistory));
        });
    }

    /**
     * Loads validated historical stop observations for the corridor from completed local trips.
     * Manual, synthetic, incomplete and passage-inferred timings are never included as evidence.
     */
    @NonNull
    private List<EtaPredictionEngine.HistoricalStopSample> loadHistoricalSamplesForRoute(
            @NonNull String targetRouteId) {
        List<EtaPredictionEngine.HistoricalStopSample> samples = new ArrayList<>();
        try {
            List<TripEntity> trips = db.tripDao()
                    .getCompletedTripsByRouteSync(targetRouteId, HISTORY_TRIP_LIMIT);
            if (trips == null) {
                return samples;
            }
            for (TripEntity trip : trips) {
                if (trip == null || trip.serviceClass == null
                        || trip.isManualEntry || trip.isSyntheticDebugData
                        || trip.isPartialJourney()) {
                    continue;
                }
                long departureReferenceMillis = trip.getOriginDepartureReferenceMillis();
                long completionMillis = trip.getCompletionTimeMillis();
                if (departureReferenceMillis <= 0L || completionMillis <= departureReferenceMillis) {
                    continue;
                }
                LocalDateTime departure = Instant.ofEpochMilli(departureReferenceMillis)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime();
                int dayOfWeek = (trip.dayOfWeek >= 1 && trip.dayOfWeek <= 7)
                        ? trip.dayOfWeek
                        : departure.getDayOfWeek().getValue();
                int departureMinute = departure.getHour() * 60 + departure.getMinute();
                List<StopTimeLogEntity> logs = db.stopTimeLogDao().getLogsForTripSync(trip.tripId);
                if (logs == null) {
                    continue;
                }
                for (StopTimeLogEntity log : logs) {
                    if (log == null) {
                        continue;
                    }
                    if (log.isPassageInferred
                            || log.isManuallyEdited
                            || "INFERRED_PASSAGE".equalsIgnoreCase(log.timingSource)
                            || "MANUAL".equalsIgnoreCase(log.timingSource)) {
                        continue;
                    }
                    EtaPredictionEngine.HistoricalStopSample sample =
                            HistoricalObservationValidator.toSample(
                                    log.stopId,
                                    departureReferenceMillis,
                                    completionMillis,
                                    log.actualReachMillis,
                                    log.actualLeaveMillis,
                                    trip.serviceClass,
                                    dayOfWeek,
                                    departureMinute,
                                    log.isManuallyEdited,
                                    log.isPassageInferred);
                    if (sample != null) {
                        samples.add(sample);
                    }
                }
            }
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
        return samples;
    }

    private void onCorridorLoaded(
            int generation,
            boolean valid,
            long newTripId,
            @Nullable RouteEntity route,
            List<RouteStopEntity> routeStops,
            List<StopEntity> stops,
            List<EtaPredictionEngine.HistoricalStopSample> loadedHistory) {
        if (destroyed || generation != sessionGeneration || !sessionInitialized) {
            cancelPendingTripRecordAsync(newTripId);
            return;
        }
        if (!valid || newTripId <= 0L || route == null || stops.isEmpty() || routeStops.isEmpty()) {
            sessionNoticeMessage = getString(R.string.timeline_route_unavailable);
            finalizeSession(SessionEnd.CANCELLED, newTripId > 0L);
            return;
        }

        tripId = newTripId;
        mapBaselineDurationSec = route.mapBaselineDurationSec;
        routeTitle = route.routeName != null ? route.routeName : "";
        routePolyline = PolylineCodec.decode(route.routePolylineEncoded);
        orderedStops = new ArrayList<>(stops);
        orderedRouteStops = new ArrayList<>(routeStops);
        historicalSamples = loadedHistory != null
                ? new ArrayList<>(loadedHistory)
                : Collections.<EtaPredictionEngine.HistoricalStopSample>emptyList();
        routeOriginStopId = route.originStopId != null
                ? route.originStopId : orderedStops.get(0).stopId;
        baselineReferenceMillis = requestedAtMillis;

        int count = Math.min(orderedStops.size(), orderedRouteStops.size());
        List<BoardingVerifier.StopInput> stopInputs = new ArrayList<>(count);
        expectedDwellSec = new int[count];
        baselineReachMillis = new long[count];
        baselineLeaveMillis = new long[count];
        predictedReachMillis = new long[count];
        predictedLeaveMillis = new long[count];
        ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
        long cumulativeDwellSec = 0L;

        for (int i = 0; i < count; i++) {
            StopEntity stop = orderedStops.get(i);
            RouteStopEntity routeStop = orderedRouteStops.get(i);
            stopInputs.add(new BoardingVerifier.StopInput(
                    stop.stopId,
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    routeStop.distanceFromOriginKm,
                    stop.coordinateStatus));
            int dwell = profile.expectedDwellSec(stop.stopType, stop.isFareStage, stop.defaultDwellSec);
            expectedDwellSec[i] = dwell;
            boolean isTerminal = (i == 0 || i == count - 1);
            int baselineDwell = isTerminal ? 0 : dwell;
            long scaledRunningSec = profile.computeRunningDurationSec(routeStop.mapBaselineOffsetSec);
            baselineReachMillis[i] = requestedAtMillis
                    + Math.max(0L, routeStop.mapBaselineOffsetSec) * 1000L;
            baselineLeaveMillis[i] = baselineReachMillis[i] + baselineDwell * 1000L;
            long reachMillis = requestedAtMillis + (scaledRunningSec + cumulativeDwellSec) * 1000L;
            predictedReachMillis[i] = reachMillis;
            predictedLeaveMillis[i] = reachMillis + baselineDwell * 1000L;
            cumulativeDwellSec += baselineDwell;
        }
        actualReachLoggedMillis = new long[count];
        actualLeaveLoggedMillis = new long[count];
        passageInferred = new boolean[count];

        if (count > 0) {
            initialBaselineArrivalMillis = baselineReachMillis[count - 1];
            initialExpectedArrivalMillis = predictedReachMillis[count - 1];
            livePredictedArrivalMillis = initialExpectedArrivalMillis;
            predictionSource = EtaEstimateSource.SERVICE_CLASS_BASELINE;
            predictionConfidence = 0.5;
            persistInitialPredictionAsync();
        }

        boardingGeometry = BoardingVerifier.RouteGeometry.of(routePolyline, stopInputs);
        stopNodes = boardingGeometry.mappedNodes;
        stopNodeRouteIndices = boardingGeometry.mappedRouteIndices;
        routeMatcher = new RouteMatcher(routePolyline, stopNodes);
        // No verified boarding position exists yet; first accepted fix sets the stop index.
        currentStopIndex = -1;
        if (boardingGeometry.mappedNodes.isEmpty()) {
            sessionNoticeMessage = getString(R.string.timeline_verification_off_route);
            finalizeSession(SessionEnd.CANCELLED, true);
            return;
        }
        sessionActive = true;
        // Persist recovery as soon as the trip exists, before the first GPS fix arrives.
        persistRecoveryState(true);
        updateNotification(true);

        if (simulateGps) {
            startSimulationFeed();
            return;
        }
        if (!hasLocationPermission()) {
            finalizeSession(SessionEnd.CANCELLED, true);
            return;
        }
        requestLocationUpdates();
    }

    private void cancelPendingTripRecord(long tripRecordId) {
        if (tripRecordId <= 0L) {
            return;
        }
        TripEntity existing = db.tripDao().getByIdSync(tripRecordId);
        if (existing != null
                && existing.getEffectiveStatus() == JourneyStatus.PENDING_LOCATION_VERIFICATION) {
            existing.journeyStatus = JourneyStatus.CANCELLED;
            existing.journeyOutcome = JourneyOutcome.CANCELLED;
            db.tripDao().update(existing);
        }
    }

    private void cancelPendingTripRecordAsync(long tripRecordId) {
        if (tripRecordId <= 0L) {
            return;
        }
        executors.diskIO().execute(() -> cancelPendingTripRecord(tripRecordId));
    }

    private void persistInitialPredictionAsync() {
        final long tripIdSnapshot = tripId;
        if (tripIdSnapshot <= 0L) {
            return;
        }
        final long baselineArrival = initialBaselineArrivalMillis;
        final long expectedArrival = initialExpectedArrivalMillis;
        final long livePredicted = livePredictedArrivalMillis;
        final EtaEstimateSource sourceSnapshot = predictionSource;
        final double confidenceSnapshot = predictionConfidence;
        final String originStopId = routeOriginStopId;
        executors.diskIO().execute(() -> {
            TripEntity existing = db.tripDao().getByIdSync(tripIdSnapshot);
            if (existing != null) {
                existing.routeOriginStopId = originStopId;
                existing.initialBaselineArrivalMillis = baselineArrival;
                existing.initialExpectedArrivalMillis = expectedArrival;
                existing.livePredictedArrivalMillis = livePredicted;
                existing.predictionSource = sourceSnapshot;
                existing.predictionConfidence = confidenceSnapshot;
                db.tripDao().update(existing);
            }
        });
    }

    private void requestLocationUpdates() {
        if (locationUpdatesRequested || simulateGps) {
            return;
        }
        if (!hasLocationPermission()) {
            sessionNoticeMessage = getString(R.string.timeline_notice_location_permission_revoked);
            finalizeSession(SessionEnd.CANCELLED, true);
            return;
        }
        try {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
            locationUpdatesRequested = true;
            startPermissionWatchdog();
        } catch (SecurityException e) {
            sessionNoticeMessage = getString(R.string.timeline_notice_location_permission_revoked);
            finalizeSession(SessionEnd.CANCELLED, true);
        }
    }

    /**
     * Permission revocation does not reliably deliver another location callback, so poll the
     * foreground-location grant while real location updates are registered and cancel the
     * session honestly if the user removes it from system settings.
     */
    private void startPermissionWatchdog() {
        stopPermissionWatchdog();
        if (simulationHandler == null) {
            simulationHandler = new Handler(Looper.getMainLooper());
        }
        permissionWatchdog = new Runnable() {
            @Override
            public void run() {
                if (destroyed || finalizing || !sessionInitialized
                        || !locationUpdatesRequested || simulateGps) {
                    return;
                }
                if (!hasLocationPermission()) {
                    ensureLocationPermissionForTracking();
                    return;
                }
                if (simulationHandler != null) {
                    simulationHandler.postDelayed(this, PERMISSION_WATCHDOG_INTERVAL_MS);
                }
            }
        };
        simulationHandler.postDelayed(permissionWatchdog, PERMISSION_WATCHDOG_INTERVAL_MS);
    }

    private void stopPermissionWatchdog() {
        if (simulationHandler != null && permissionWatchdog != null) {
            simulationHandler.removeCallbacks(permissionWatchdog);
        }
        permissionWatchdog = null;
    }

    /**
     * Starts the explicitly activated developer GPS simulation along the saved route polyline.
     * No device location updates are requested and the trip is flagged as synthetic. Generated
     * fixes model acceleration, service-class cruise speed, braking/dwell at eligible mapped
     * stops, and a terminal dwell before automatic simulator-only completion.
     */
    private void startSimulationFeed() {
        stopSimulation();
        if (simulationHandler == null) {
            simulationHandler = new Handler(Looper.getMainLooper());
        }
        List<GpsSimulationEngine.StopSpec> stopSpecs =
                new ArrayList<>(orderedStops.size());
        for (int i = 0; i < orderedStops.size(); i++) {
            StopEntity stop = orderedStops.get(i);
            stopSpecs.add(new GpsSimulationEngine.StopSpec(
                    i,
                    stop != null && stop.hasCoordinates,
                    stop != null ? stop.latitude : 0.0,
                    stop != null ? stop.longitude : 0.0,
                    stop != null ? stop.stopType : null,
                    stop != null && stop.isFareStage,
                    stop != null ? stop.defaultDwellSec : 0,
                    stop != null ? stop.coordinateStatus : null));
        }
        GpsSimulationEngine engine = new GpsSimulationEngine(
                routePolyline, stopSpecs, serviceClass);
        if (!engine.isValid()) {
            simulationEngine = null;
            sessionNoticeMessage = getString(R.string.timeline_route_unavailable);
            finalizeSession(SessionEnd.CANCELLED, true);
            return;
        }
        simulationEngine = engine;
        simulationLastFixTimestampMillis = 0L;
        simulationFeedActive = true;
        final int runGeneration = simulationGeneration;

        // Establish the initial stationary fix at the origin before scheduling ticks.
        Location initial = buildSimulatedLocation(engine.currentResult());
        handleLocation(initial);
        if (!simulationFeedActive || runGeneration != simulationGeneration
                || finalizing || destroyed || !sessionInitialized
                || simulationEngine == null) {
            return;
        }
        // The explicit simulation start is the departure. Confirm it immediately instead of
        // waiting for the real-GPS sustained-movement window, otherwise the engine advances
        // during that window and the first stop appears to be reached instantly.
        if (journeyStatus == JourneyStatus.WAITING_AT_ORIGIN
                || journeyStatus == JourneyStatus.WAITING_FOR_DEPARTURE) {
            confirmDeparture(System.currentTimeMillis());
        }
        if (!simulationFeedActive || runGeneration != simulationGeneration
                || finalizing || destroyed || !sessionInitialized
                || simulationEngine == null) {
            return;
        }

        simulationRunnable = new Runnable() {
            @Override
            public void run() {
                if (!simulationFeedActive || runGeneration != simulationGeneration
                        || finalizing || destroyed || !sessionInitialized
                        || simulationEngine == null) {
                    return;
                }
                GpsSimulationEngine.TickResult tick =
                        simulationEngine.advance(SIMULATION_TICK_SECONDS);
                Location simulated = buildSimulatedLocation(tick);
                handleLocation(simulated);
                if (!simulationFeedActive || runGeneration != simulationGeneration
                        || finalizing || destroyed || !sessionInitialized
                        || simulationEngine == null) {
                    return;
                }
                if (tick.completed || simulationEngine.isCompleted()) {
                    completeSimulationAfterTerminalDwell();
                    return;
                }
                if (simulationHandler != null) {
                    simulationHandler.postDelayed(this, SIMULATION_TICK_MS);
                }
            }
        };
        simulationHandler.postDelayed(simulationRunnable, SIMULATION_TICK_MS);
    }

    @NonNull
    private Location buildSimulatedLocation(@NonNull GpsSimulationEngine.TickResult tick) {
        long nowMillis = System.currentTimeMillis();
        if (simulationLastFixTimestampMillis > 0L
                && nowMillis <= simulationLastFixTimestampMillis) {
            nowMillis = simulationLastFixTimestampMillis + 1L;
        }
        simulationLastFixTimestampMillis = nowMillis;
        Location simulated = new Location("runtime_developer_simulation");
        simulated.setLatitude(tick.latitude);
        simulated.setLongitude(tick.longitude);
        simulated.setAccuracy(5f);
        simulated.setSpeed((float) Math.max(0.0, tick.speedKmh / 3.6));
        simulated.setBearing((float) tick.bearingDegrees);
        simulated.setTime(nowMillis);
        simulated.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        return simulated;
    }

    /**
     * Simulator-only completion path invoked only after the engine reports that the full terminal
     * dwell has elapsed. For a mapped destination this confirms the pending arrival through the
     * existing vehicle-exit transition; real trips never call this path.
     */
    private void completeSimulationAfterTerminalDwell() {
        if (!simulateGps || !simulationFeedActive || finalizing || destroyed
                || !sessionInitialized) {
            return;
        }
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        if (analyzer != null && (analyzer.isArrivalPending()
                || (analysis != null && analysis.state == TripState.ARRIVAL_PENDING))) {
            analysis = analyzer.confirmVehicleExit();
        }
        if (analysis != null) {
            updateLivePrediction(analysis);
        }
        arrivalConfirmationPending = false;
        currentStopIndex = Math.max(0, orderedStops.size() - 1);
        finalizeSession(SessionEnd.COMPLETED, true);
    }

    private void stopSimulation() {
        simulationGeneration++;
        simulationFeedActive = false;
        if (simulationHandler != null) {
            if (simulationRunnable != null) {
                simulationHandler.removeCallbacks(simulationRunnable);
            }
            simulationHandler.removeCallbacksAndMessages(null);
        }
        simulationRunnable = null;
        permissionWatchdog = null;
        simulationEngine = null;
        simulationLastFixTimestampMillis = 0L;
    }

    private void stopLocationUpdates() {
        stopPermissionWatchdog();
        if (locationUpdatesRequested && fusedLocationClient != null && locationCallback != null) {
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback);
            } catch (RuntimeException ignored) {
                // Best effort cleanup.
            }
            locationUpdatesRequested = false;
        }
    }

    // ---------------------------------------------------------------------
    // Pause / resume / stop
    // ---------------------------------------------------------------------

    private void handlePauseResume(boolean pause) {
        if (!sessionInitialized) {
            return;
        }
        if (!ensureLocationPermissionForTracking()) {
            return;
        }
        if (pause && journeyStatus != JourneyStatus.ACTIVE) {
            return;
        }
        if (!pause && (!paused || journeyStatus != JourneyStatus.PAUSED)) {
            return;
        }
        if (paused != pause) {
            paused = pause;
            previousLocation = null;
            lastTickElapsedMillis = SystemClock.elapsedRealtime();
            departureEvidence.reset();
            stableSpeedEstimator.clear();
            if (gpsFixFilter != null) {
                gpsFixFilter.reset();
            }
            if (routeMatcher != null) {
                if (routeMatcher.isInitialized()) {
                    // Re-anchor at the last accepted progress so the first fix after resume is
                    // matched locally without integrating pre-pause motion across the pause gap.
                    routeMatcher.anchorAt(
                            routeMatcher.getLastAlongRouteMeters(), System.currentTimeMillis());
                } else {
                    routeMatcher.reset();
                }
            }
            if (paused) {
                lastReportedSpeedKmh = 0.0;
                if (journeyStatus != JourneyStatus.PAUSED) {
                    statusBeforePause = journeyStatus;
                    setJourneyStatus(JourneyStatus.PAUSED, true);
                }
            } else {
                lastReportedSpeedKmh = 0.0;
                consecutiveRejectedFixes = 0;
                trackingQuality = TrackingQuality.OK;
                JourneyStatus target = statusBeforePause != null
                        && statusBeforePause != JourneyStatus.PAUSED
                        ? statusBeforePause : JourneyStatus.ACTIVE;
                statusBeforePause = null;
                setJourneyStatus(target, true);
            }
            persistRecoveryState(true);
        }
        publishSnapshot(false);
        updateNotification(true);
    }

    private void handleStop(@Nullable Intent intent) {
        if (!sessionInitialized) {
            String fallbackRoute = intent != null ? intent.getStringExtra(EXTRA_ROUTE_ID) : null;
            if (fallbackRoute != null && !fallbackRoute.trim().isEmpty()) {
                routeId = fallbackRoute.trim();
                paused = false;
                lastReportedSpeedKmh = 0.0;
                publishFinalSnapshot(0L, 0L, 0L, 0L, 0L, 0.0, 0.0,
                        TripState.WAITING, JourneyStatus.CANCELLED, null);
            }
            stopSelf();
            return;
        }
        if (finalizing || destroyed) {
            return;
        }
        if (recoveryLoadPending) {
            // Stop pressed before the saved corridor finished loading: end the service
            // attempt without overwriting the persisted recovery snapshot.
            String notice = getString(R.string.recovery_resume_stopped);
            clearStopConfirmation();
            recoveryLoadPending = false;
            recoverySession = false;
            resumeVerificationPending = false;
            resumeVerifier = null;
            sessionActive = false;
            sessionInitialized = false;
            paused = false;
            finalizing = true;
            sessionGeneration++;
            stopLocationUpdates();
            stopSimulation();
            sessionNoticeMessage = notice;
            publishFinalSnapshot(0L, 0L, 0L, 0L, 0L, 0.0, 0.0,
                    TripState.WAITING, JourneyStatus.INTERRUPTED, notice);
            stopForegroundAndStopSelf();
            return;
        }
        if (recoverySession && resumeVerificationPending) {
            clearStopConfirmation();
            abortResumeRecovery(getString(R.string.recovery_resume_stopped));
            return;
        }
        if (journeyStatus != JourneyStatus.ACTIVE && journeyStatus != JourneyStatus.PAUSED) {
            // Waiting/verification sessions have no partial journey to confirm.
            clearStopConfirmation();
            finalizeSession(SessionEnd.CANCELLED, true);
            return;
        }
        beginStopConfirmation();
    }

    private void beginStopConfirmation() {
        if (!sessionInitialized || finalizing || destroyed) {
            return;
        }
        StopAlightDecision.Result decision =
                StopAlightDecision.evaluate(buildStopAlightInput());
        clearStopConfirmation();
        pendingStopRequestMillis = System.currentTimeMillis();
        stopConfirmationPending = true;
        if (decision.confirmsAlighting()
                && decision.stopIndex >= 0
                && decision.stopIndex < orderedStops.size()) {
            StopEntity stop = orderedStops.get(decision.stopIndex);
            pendingAlightCandidate = true;
            pendingAlightStopIndex = decision.stopIndex;
            pendingAlightStopId = stop.stopId;
            String name = stop.stopName != null ? stop.stopName.trim() : "";
            pendingAlightStopName = name.isEmpty() ? stop.stopId : name;
        } else {
            pendingAlightCandidate = false;
            pendingAlightStopIndex = -1;
            pendingAlightStopId = null;
            pendingAlightStopName = null;
        }
        // Persist immediately so process death while the dialog is open does not lose the
        // rider's Stop Trip request or its original request timestamp.
        persistRecoveryState(true);
        publishSnapshot(false);
        updateNotification(true);
    }

    @NonNull
    private StopAlightDecision.Input buildStopAlightInput() {
        StopAlightDecision.Input input = new StopAlightDecision.Input();
        input.sessionActive = sessionInitialized && sessionActive;
        input.journeyStatus = journeyStatus;
        input.paused = paused;
        input.finalizing = finalizing;
        input.gpsAvailable = gpsAvailable;
        input.trackingQuality = trackingQuality;
        input.accuracyMeters = lastAcceptedAccuracyMeters;
        input.offRoute = lastOffRoute;
        input.stopCount = orderedStops.size();
        input.matchedStopIndex = lastMatchedStopIndex;
        input.distanceToMatchedStopMeters = lastMatchedStopDistanceMeters;
        input.stopRadiusMeters = stopRadiusMeters;
        if (lastMatchedStopIndex >= 0 && lastMatchedStopIndex < orderedStops.size()) {
            StopEntity matchedStop = orderedStops.get(lastMatchedStopIndex);
            input.matchedStopHasCoordinates = StopCoordinatePolicy.hasPin(
                    matchedStop.hasCoordinates,
                    matchedStop.latitude,
                    matchedStop.longitude,
                    matchedStop.coordinateStatus);
            input.matchedStopCoordinateStatus = StopCoordinatePolicy.normalizeStatus(
                    matchedStop.hasCoordinates,
                    matchedStop.latitude,
                    matchedStop.longitude,
                    matchedStop.coordinateStatus);
        } else {
            input.matchedStopHasCoordinates = false;
            input.matchedStopCoordinateStatus = null;
        }
        input.insideStopIndex = insideStopIndex;
        input.activeStopLogStopIndex = activeStopLog != null ? activeStopLog.stopIndex : -1;
        input.boardingStopIndex = boardingStopIndex;
        input.lastReachedStopIndex = lastReachedStopIndex;
        input.speedKmh = lastReportedSpeedKmh;
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        if (analysis != null) {
            input.analyzerState = analysis.state;
            input.currentHaltDurationSec = analysis.currentHaltDurationSec;
            input.stationaryWarningActive = analysis.stationaryWarningActive;
            input.activeHaltReason = analysis.activeHaltReason;
        }
        input.lastObservedHaltAtStop = lastObservedHaltAtStop;
        return input;
    }

    private void handleConfirmAlight(@Nullable Intent intent) {
        if (!sessionInitialized || finalizing || destroyed
                || !stopConfirmationPending || !pendingAlightCandidate) {
            return;
        }
        String expectedStopId = intent != null
                ? intent.getStringExtra(EXTRA_ALIGHT_STOP_ID) : null;
        if (expectedStopId != null && !expectedStopId.equals(pendingAlightStopId)) {
            return;
        }
        if (pendingAlightStopIndex < 0 || pendingAlightStopIndex >= orderedStops.size()) {
            return;
        }
        finalizeSession(SessionEnd.PARTIAL_ALIGHTED, true);
    }

    private void handleStopWithoutAlighting() {
        if (!sessionInitialized) {
            stopSelf();
            return;
        }
        if (finalizing || destroyed) {
            return;
        }
        clearStopConfirmation();
        finalizeSession(SessionEnd.CANCELLED, true);
    }

    private void handleKeepTracking() {
        if (!sessionInitialized || finalizing || destroyed) {
            return;
        }
        boolean hadPending = stopConfirmationPending;
        clearStopConfirmation();
        if (!hadPending) {
            return;
        }
        // Location fixes were frozen while the confirmation dialog was open. Resume cleanly
        // without billing the dialog time as motion or treating it as a signal gap.
        lastTickElapsedMillis = SystemClock.elapsedRealtime();
        previousLocation = null;
        departureEvidence.reset();
        if (routeMatcher != null && routeMatcher.isInitialized()) {
            routeMatcher.anchorAt(routeMatcher.getLastAlongRouteMeters(), System.currentTimeMillis());
        }
        stableSpeedEstimator.clear();
        // Clear the persisted pending choice immediately so it cannot return after restart.
        persistRecoveryState(true);
        publishSnapshot(false);
        updateNotification(true);
    }

    private void clearStopConfirmation() {
        stopConfirmationPending = false;
        pendingAlightCandidate = false;
        pendingAlightStopIndex = -1;
        pendingAlightStopId = null;
        pendingAlightStopName = null;
        pendingStopRequestMillis = 0L;
        recoveredPendingStopRequest = null;
        recoveredPendingStopRouteId = null;
    }

    /**
     * Holds a persisted pending Stop Trip request while recovery waits for a fresh verified fix.
     * It is not shown to the rider until the fresh-fix gate and stop re-evaluation both pass.
     */
    private void configureRecoveredPendingStopRequest(
            @Nullable TrackingRecoveryStore.RecoveryState snapshot) {
        recoveredPendingStopRequest = null;
        recoveredPendingStopRouteId = null;
        if (snapshot == null) {
            return;
        }
        PendingStopRecoveryPolicy.PendingRequest pending =
                PendingStopRecoveryPolicy.fromSnapshot(snapshot);
        if (pending == null) {
            return;
        }
        recoveredPendingStopRequest = pending;
        recoveredPendingStopRouteId = snapshot.routeId;
    }

    /**
     * Manual fallback for departure/boarding confirmation while ActivityRecognition is
     * unavailable or denied. Only valid from a verified waiting state.
     */
    private void handleManualConfirmDeparture() {
        if (!sessionInitialized || finalizing || destroyed) {
            return;
        }
        if (journeyStatus != JourneyStatus.WAITING_AT_ORIGIN
                && journeyStatus != JourneyStatus.WAITING_FOR_DEPARTURE) {
            return;
        }
        long nowMillis = System.currentTimeMillis();
        departureEvidence.reset();
        confirmDeparture(nowMillis);
    }

    private void confirmDeparture(long nowMillis) {
        boolean fromOrigin = journeyStatus == JourneyStatus.WAITING_AT_ORIGIN;
        if (boardingStopId == null) {
            int idx = boardingStopIndex >= 0 ? boardingStopIndex : currentStopIndex;
            if (idx >= 0 && idx < orderedStops.size()) {
                boardingStopId = orderedStops.get(idx).stopId;
            }
        }
        if (actualBoardingMillis == null) {
            actualBoardingMillis = nowMillis;
        }
        if (fromOrigin) {
            if (observedOriginDepartureMillis == null) {
                observedOriginDepartureMillis = nowMillis;
            }
        } else {
            int idx = boardingStopIndex >= 0 ? boardingStopIndex : currentStopIndex;
            long offsetSec = (idx >= 0 && idx < orderedRouteStops.size())
                    ? Math.max(0L, orderedRouteStops.get(idx).mapBaselineOffsetSec)
                    : 0L;
            if (inferredOriginDepartureMillis == null) {
                inferredOriginDepartureMillis = nowMillis - offsetSec * 1000L;
            }
        }
        if (boardingStopIndex < 0 && currentStopIndex >= 0) {
            boardingStopIndex = currentStopIndex;
        }
        if (boardingStopIndex >= 0 && boardingStopIndex < orderedStops.size()) {
            currentStopIndex = boardingStopIndex;
            if (routeMatcher == null) {
                routeMatcher = new RouteMatcher(routePolyline, stopNodes);
            }
            anchorRouteMatcherAtStop(boardingStopIndex, nowMillis);
        }
        lastOffRoute = false;
        departureEvidence.reset();
        stableSpeedEstimator.clear();
        // Ensure the boarding/origin stop gets an observed log even when departure is confirmed
        // after the bus has already moved beyond the stop geofence.
        int boardingIndex = boardingStopIndex >= 0 ? boardingStopIndex : currentStopIndex;
        if (insideStopIndex < 0 && boardingIndex >= 0 && boardingIndex < orderedStops.size()) {
            reachStop(boardingIndex, nowMillis);
        }
        updateLivePrediction(null);
        setJourneyStatus(JourneyStatus.ACTIVE, true);
        persistRecoveryState(true);
        publishSnapshot(false);
        updateNotification(true);
    }

    /**
     * Re-anchors the progressive matcher at the last accepted along-route progress after a
     * signal-loss gap so the next accepted fix is matched locally instead of integrating
     * movement across the missing interval.
     */
    private void reanchorRouteMatcherAfterGap(long nowMillis) {
        if (routeMatcher == null) {
            return;
        }
        if (routeMatcher.isInitialized()) {
            routeMatcher.anchorAt(routeMatcher.getLastAlongRouteMeters(), nowMillis);
        } else {
            routeMatcher.reset();
        }
    }

    private void anchorRouteMatcherAtStop(int stopIndex, long timestampMillis) {
        if (routeMatcher == null || boardingGeometry == null) {
            return;
        }
        double alongMeters = stopAlongRouteMeters(stopIndex);
        if (Double.isNaN(alongMeters)) {
            return;
        }
        if (routeMatcher.anchorAt(alongMeters, timestampMillis)) {
            syncProgressFromMatcherAnchor();
        }
    }

    private double stopAlongRouteMeters(int stopIndex) {
        if (boardingGeometry == null || stopIndex < 0) {
            return Double.NaN;
        }
        List<RouteSnapper.StopNode> nodes = boardingGeometry.mappedNodes;
        List<Integer> indices = boardingGeometry.mappedRouteIndices;
        int count = Math.min(nodes.size(), indices.size());
        for (int i = 0; i < count; i++) {
            if (indices.get(i) == stopIndex) {
                return Math.max(0.0, nodes.get(i).distanceFromOriginKm * 1000.0);
            }
        }
        return Double.NaN;
    }

    private void syncProgressFromMatcherAnchor() {
        if (routeMatcher == null || !routeMatcher.isInitialized()) {
            return;
        }
        double alongMeters = routeMatcher.getLastAlongRouteMeters();
        lastAcceptedAlongRouteMeters = alongMeters;
        currentDistanceAlongRouteKm = alongMeters / 1000.0;
        double totalMeters = routeMatcher.getTotalLengthMeters();
        if (totalMeters > 0.0) {
            currentProgressFraction = Math.max(0.0, Math.min(1.0, alongMeters / totalMeters));
            lastProgressFraction = currentProgressFraction;
        }
    }

    /**
     * Explicit user confirmation fallback for destination arrival when no vehicle-exit/activity
     * transition is available. Completes a pending destination arrival.
     */
    private void handleManualConfirmArrival() {
        if (!sessionInitialized || finalizing || destroyed || analyzer == null) {
            return;
        }
        if (journeyStatus != JourneyStatus.ACTIVE
                && journeyStatus != JourneyStatus.PAUSED) {
            return;
        }
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis = analyzer.confirmArrivalByUser();
        if (analysis.state == TripState.ARRIVED) {
            arrivalConfirmationPending = false;
            currentStopIndex = Math.max(0, orderedStops.size() - 1);
            updateLivePrediction(analysis);
            publishSnapshot(false);
            finalizeSession(SessionEnd.COMPLETED, true);
        } else {
            publishSnapshot(false);
            updateNotification(true);
        }
    }

    private void finalizeSession(@NonNull SessionEnd end, boolean persistTrip) {
        if (finalizing) {
            return;
        }
        finalizing = true;
        sessionGeneration++;
        stopLocationUpdates();
        stopSimulation();
        boolean partial = end == SessionEnd.PARTIAL_ALIGHTED;
        boolean completed = end == SessionEnd.COMPLETED || partial;
        if (simulatedTrip) {
            String confirmNotice = getString(R.string.timeline_notice_confirm_arrival);
            if (end == SessionEnd.COMPLETED) {
                if (sessionNoticeMessage == null
                        || sessionNoticeMessage.equals(confirmNotice)) {
                    sessionNoticeMessage = getString(
                            R.string.timeline_notice_simulation_completed);
                }
            } else if (sessionNoticeMessage == null) {
                sessionNoticeMessage = getString(
                        R.string.timeline_notice_simulation_stopped);
            }
        }
        if (partial) {
            sessionNoticeMessage = getString(R.string.timeline_notice_partial_journey_recorded);
        }

        long nowMillis = System.currentTimeMillis();
        long eventEndMillis = partial && pendingStopRequestMillis > 0L
                ? pendingStopRequestMillis : nowMillis;
        boolean preserveResumedStopState = recoverySession && resumeVerificationPending;
        if (insideStopIndex >= 0 && !preserveResumedStopState) {
            if (activeStopLog != null) {
                leaveStop(insideStopIndex, eventEndMillis);
            }
            insideStopIndex = -1;
        }

        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        final long movingSec = analysis != null ? analysis.totalMovingSec : 0L;
        final long dwellSec = analysis != null ? analysis.totalStopDwellSec : 0L;
        final long trafficSec = analysis != null ? analysis.totalTrafficDelaySec : 0L;
        final long unexpectedHaltSec = analysis != null ? analysis.getTotalUnexpectedHaltSec() : 0L;
        final long slowCongestionSec = analysis != null ? analysis.getTotalSlowCongestionSec() : 0L;

        double avgSpeed = 0.0;
        if (movingSec > 0) {
            avgSpeed = (totalDistanceMeters / 1000.0) / (movingSec / 3600.0);
        } else if (requestedAtMillis > 0L && eventEndMillis > requestedAtMillis) {
            double hours = (eventEndMillis - requestedAtMillis) / 3600000.0;
            if (hours > 0.0) {
                avgSpeed = (totalDistanceMeters / 1000.0) / hours;
            }
        }
        if (topSpeedKmh > 0.0 && avgSpeed > topSpeedKmh) {
            avgSpeed = topSpeedKmh;
        }
        final double finalAvgSpeed = avgSpeed;
        final double finalTopSpeed = topSpeedKmh;
        final long finalTripId = tripId;
        boolean wasWaitingForVerificationOrDeparture =
                journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION
                        || journeyStatus == JourneyStatus.WAITING_AT_ORIGIN
                        || journeyStatus == JourneyStatus.WAITING_FOR_DEPARTURE;
        JourneyStatus preFinalStatus = journeyStatus;
        final JourneyStatus finalStatus;
        if (completed) {
            finalStatus = JourneyStatus.COMPLETED;
        } else if (end == SessionEnd.CANCELLED) {
            finalStatus = JourneyStatus.CANCELLED;
        } else {
            finalStatus = JourneyStatus.INTERRUPTED;
        }
        if (end == SessionEnd.INTERRUPTED) {
            if (preFinalStatus != null && preFinalStatus.isRecoverable()) {
                recoveryLiveStatus = preFinalStatus;
            } else if (recoveryLiveStatus == null || !recoveryLiveStatus.isRecoverable()) {
                recoveryLiveStatus = null;
            }
        }
        final JourneyOutcome finalOutcome;
        if (partial) {
            finalOutcome = JourneyOutcome.ALIGHTED_EARLY;
        } else if (end == SessionEnd.COMPLETED) {
            finalOutcome = JourneyOutcome.DESTINATION_REACHED;
        } else if (end == SessionEnd.CANCELLED) {
            finalOutcome = JourneyOutcome.CANCELLED;
        } else {
            finalOutcome = JourneyOutcome.INTERRUPTED;
        }
        journeyStatus = finalStatus;
        final Long completionMillis = completed ? eventEndMillis : null;
        final Long arrivalMillis = end == SessionEnd.COMPLETED ? eventEndMillis : null;
        final Long alightingMillis = partial ? eventEndMillis : null;
        final String alightingStopId = partial ? pendingAlightStopId : null;
        final Integer deviationMinutes;
        if (end == SessionEnd.COMPLETED) {
            deviationMinutes = TripArrivalStatus.evaluate(
                    eventEndMillis,
                    initialExpectedArrivalMillis,
                    resolveDisplayStartReferenceMillis()).signedDeviationMinutesOrNull();
        } else {
            deviationMinutes = null;
        }

        if (persistTrip && finalTripId > 0L) {
            final String originStopId = routeOriginStopId;
            final String boardingStopIdSnapshot = boardingStopId;
            final Long boardingStandSnapshot = boardingStandReachedMillis;
            final Long actualBoardingSnapshot = actualBoardingMillis;
            final Long observedOriginSnapshot = observedOriginDepartureMillis;
            final Long inferredOriginSnapshot = inferredOriginDepartureMillis;
            final Long livePredictedSnapshot = livePredictedArrivalMillis > 0L
                    ? livePredictedArrivalMillis : null;
            final String predictionSourceSnapshot = predictionSource.name();
            final double predictionConfidenceSnapshot = predictionConfidence;
            executors.diskIO().execute(() -> {
                TripEntity existing = db.tripDao().getByIdSync(finalTripId);
                if (existing != null) {
                    existing.journeyStatus = finalStatus;
                    existing.journeyOutcome = finalOutcome;
                    existing.alightingStopId = alightingStopId;
                    existing.actualAlightingMillis = alightingMillis;
                    existing.actualCompletionMillis = completionMillis;
                    existing.actualArrivalMillis = arrivalMillis;
                    existing.arrivalDeviationMinutes = deviationMinutes;
                    existing.livePredictedArrivalMillis = livePredictedSnapshot;
                    existing.predictionSource = EtaEstimateSource.valueOf(predictionSourceSnapshot);
                    existing.predictionConfidence = predictionConfidenceSnapshot;
                    if (originStopId != null) {
                        existing.routeOriginStopId = originStopId;
                    }
                    if (boardingStopIdSnapshot != null) {
                        existing.boardingStopId = boardingStopIdSnapshot;
                        existing.startStopId = boardingStopIdSnapshot;
                    }
                    if (boardingStandSnapshot != null) {
                        existing.boardingStandReachedMillis = boardingStandSnapshot;
                    }
                    if (actualBoardingSnapshot != null) {
                        existing.actualBoardingMillis = actualBoardingSnapshot;
                    }
                    if (observedOriginSnapshot != null) {
                        existing.observedOriginDepartureMillis = observedOriginSnapshot;
                    }
                    if (inferredOriginSnapshot != null) {
                        existing.inferredOriginDepartureMillis = inferredOriginSnapshot;
                    }
                    existing.totalMovingSec = movingSec;
                    existing.totalStopDwellSec = dwellSec;
                    existing.totalTrafficDelaySec = trafficSec;
                    existing.totalUnexpectedHaltSec = unexpectedHaltSec;
                    existing.totalSlowCongestionSec = slowCongestionSec;
                    existing.avgSpeedKmh = finalAvgSpeed;
                    existing.topSpeedKmh = finalTopSpeed;
                    existing.mapBaselineDurationSec = mapBaselineDurationSec;
                    db.tripDao().update(existing);
                }
            });
        }

        if (end == SessionEnd.INTERRUPTED) {
            persistRecoveryState(true);
        } else if (tripId > 0L) {
            TrackingRecoveryStore.clear(this, tripId);
        } else {
            TrackingRecoveryStore.clear(this);
        }

        lastReportedSpeedKmh = 0.0;
        clearStopConfirmation();
        if (partial) {
            currentStopIndex = Math.max(0, Math.min(orderedStops.size() - 1,
                    currentStopIndex >= 0 ? currentStopIndex : 0));
        }
        TripState finalTripState = end == SessionEnd.COMPLETED
                ? TripState.ARRIVED
                : ((end == SessionEnd.CANCELLED || partial)
                ? TripState.WAITING
                : (wasWaitingForVerificationOrDeparture || analysis == null
                        ? TripState.WAITING
                        : analysis.state));
        publishFinalSnapshot(movingSec, dwellSec, trafficSec,
                unexpectedHaltSec, slowCongestionSec,
                finalAvgSpeed, finalTopSpeed, finalTripState, finalStatus,
                sessionNoticeMessage);
        sessionActive = false;
        sessionInitialized = false;
        paused = false;
        recoverySession = false;
        recoveryLoadPending = false;
        resumeVerificationPending = false;
        resumeVerifier = null;
        stopForegroundAndStopSelf();
    }

    /**
     * Mirrors {@link TripEntity#getDisplayStartMillis()} so final arrival status uses the same
     * recorded start reference that history rows will later compare against the expected arrival.
     */
    private long resolveDisplayStartReferenceMillis() {
        if (observedOriginDepartureMillis != null && observedOriginDepartureMillis > 0L) {
            return observedOriginDepartureMillis;
        }
        if (inferredOriginDepartureMillis != null && inferredOriginDepartureMillis > 0L) {
            return inferredOriginDepartureMillis;
        }
        if (actualBoardingMillis != null && actualBoardingMillis > 0L) {
            return actualBoardingMillis;
        }
        if (boardingStandReachedMillis != null && boardingStandReachedMillis > 0L) {
            return boardingStandReachedMillis;
        }
        return Math.max(0L, requestedAtMillis);
    }

    private void stopForegroundAndStopSelf() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    // ---------------------------------------------------------------------
    // Location processing
    // ---------------------------------------------------------------------

    private void handleLocation(@NonNull Location location) {
        if (!sessionActive || finalizing || destroyed || analyzer == null
                || boardingGeometry == null || boardingGeometry.mappedNodes.isEmpty()) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (recoverySession && resumeVerificationPending) {
            handleRecoveryVerificationFix(location, nowElapsed);
            return;
        }
        if (stopConfirmationPending) {
            // Freeze stop/week progress while the rider answers the Stop Trip dialog.
            previousLocation = location;
            lastTickElapsedMillis = nowElapsed;
            return;
        }
        if (paused) {
            previousLocation = location;
            lastTickElapsedMillis = nowElapsed;
            persistRecoveryState(false);
            return;
        }
        if (lastTickElapsedMillis > 0L && nowElapsed - lastTickElapsedMillis > MAX_LOCATION_GAP_MS) {
            // Long update gap / signal loss: re-anchor without inventing moving/dwell time.
            trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
            previousLocation = null;
            lastTickElapsedMillis = nowElapsed;
            consecutiveRejectedFixes = 0;
            lastReportedSpeedKmh = 0.0;
            lastMatchedStopIndex = -1;
            lastMatchedStopDistanceMeters = Double.NaN;
            departureEvidence.reset();
            gpsFixFilter.reset();
            stableSpeedEstimator.clear();
            reanchorRouteMatcherAfterGap(System.currentTimeMillis());
            persistRecoveryState(true);
            publishSnapshot(false);
            return;
        }

        double accuracyMeters = location.hasAccuracy()
                ? (double) location.getAccuracy() : Double.NaN;
        double bearingDegrees = location.hasBearing() && !Float.isNaN(location.getBearing())
                ? (double) location.getBearing() : Double.NaN;
        long nowMillis = System.currentTimeMillis();
        // Keep speed NaN when the raw fix carries no usable speed so the filter derives a
        // speed from displacement when available.
        boolean hasReportedSpeed = location.hasSpeed()
                && !Float.isNaN(location.getSpeed());
        double rawSpeedKmh = hasReportedSpeed
                ? Math.max(0.0, location.getSpeed() * 3.6) : Double.NaN;
        BoardingVerifier.FixSample fix = new BoardingVerifier.FixSample(
                location.getTime(),
                location.getLatitude(),
                location.getLongitude(),
                accuracyMeters,
                rawSpeedKmh,
                bearingDegrees);

        GpsFixFilter.FilterResult filterResult = gpsFixFilter.observe(fix, nowMillis);
        if (filterResult.status == GpsFixFilter.Status.SIGNAL_GAP) {
            // Signal-loss gap recovered: re-anchor without inventing movement across the gap.
            trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
            previousLocation = null;
            lastTickElapsedMillis = nowElapsed;
            consecutiveRejectedFixes = 0;
            lastReportedSpeedKmh = 0.0;
            lastMatchedStopIndex = -1;
            lastMatchedStopDistanceMeters = Double.NaN;
            departureEvidence.reset();
            stableSpeedEstimator.clear();
            reanchorRouteMatcherAfterGap(System.currentTimeMillis());
            persistRecoveryState(true);
            publishSnapshot(false);
            return;
        }
        if (!filterResult.accepted) {
            // Rejected fix: never advances progress, stops, timers or departure evidence.
            consecutiveRejectedFixes++;
            previousLocation = null;
            lastTickElapsedMillis = nowElapsed;
            lastMatchedStopIndex = -1;
            lastMatchedStopDistanceMeters = Double.NaN;
            departureEvidence.reset();
            // A rejected/noisy fix must not keep stale speed evidence alive.
            stableSpeedEstimator.clear();
            if (consecutiveRejectedFixes >= 5) {
                trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
            }
            publishSnapshot(false);
            return;
        }
        consecutiveRejectedFixes = 0;
        gpsAvailable = true;
        lastAcceptedLocation = location;
        lastAcceptedAccuracyMeters = accuracyMeters;
        if (sessionNoticeMessage != null
                && sessionNoticeMessage.equals(getString(R.string.timeline_notice_gps_unavailable))) {
            sessionNoticeMessage = null;
        }
        double sanitizedSpeed = filterResult.derivedSpeedKmh;
        // Normalize the fix with the sanitized/derived speed for verification and
        // departure evidence, which require a speed value.
        BoardingVerifier.FixSample normalizedFix = new BoardingVerifier.FixSample(
                fix.timestampMillis,
                fix.latitude,
                fix.longitude,
                fix.accuracyMeters,
                sanitizedSpeed,
                bearingDegrees);

        if (journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION) {
            BoardingVerifier.VerificationResult result = BoardingVerifier.verifyInitialFix(
                    normalizedFix, nowMillis, boardingGeometry, stopRadiusMeters);
            if (result.outcome == BoardingVerifier.VerificationOutcome.INVALID_FIX) {
                return;
            }
            if (result.outcome == BoardingVerifier.VerificationOutcome.OFF_ROUTE
                    || result.outcome == BoardingVerifier.VerificationOutcome.OPPOSITE_DIRECTION) {
                lastOffRoute = result.outcome == BoardingVerifier.VerificationOutcome.OFF_ROUTE;
                trackingQuality = lastOffRoute ? TrackingQuality.OFF_ROUTE : TrackingQuality.OK;
                sessionNoticeMessage = getString(R.string.timeline_verification_off_route);
                finalizeSession(SessionEnd.CANCELLED, true);
                return;
            }
            if (result.outcome == BoardingVerifier.VerificationOutcome.ELSEWHERE_ALONG_ROUTE) {
                lastOffRoute = false;
                trackingQuality = TrackingQuality.OK;
                sessionNoticeMessage = getString(R.string.timeline_verification_not_at_stop);
                finalizeSession(SessionEnd.CANCELLED, true);
                return;
            }
            int matchedIndex = Math.max(0,
                    Math.min(orderedStops.size() - 1, result.matchedStopIndex));
            currentStopIndex = matchedIndex;
            boardingStopIndex = matchedIndex;
            boardingStopId = orderedStops.get(matchedIndex).stopId;
            if (boardingStandReachedMillis == null) {
                boardingStandReachedMillis = nowMillis;
            }
            lastOffRoute = false;
            trackingQuality = TrackingQuality.OK;
            departureEvidence.reset();
            previousLocation = location;
            lastTickElapsedMillis = nowElapsed;
            lastReportedSpeedKmh = sanitizedSpeed;
            lastAcceptedBearingDegrees = bearingDegrees;
            JourneyStatus waitingStatus =
                    result.outcome == BoardingVerifier.VerificationOutcome.AT_ORIGIN
                            ? JourneyStatus.WAITING_AT_ORIGIN
                            : JourneyStatus.WAITING_FOR_DEPARTURE;
            setJourneyStatus(waitingStatus, true);
            persistRecoveryState(true);
            publishSnapshot(false);
            updateNotification(true);
            return;
        }

        if (journeyStatus == JourneyStatus.WAITING_AT_ORIGIN
                || journeyStatus == JourneyStatus.WAITING_FOR_DEPARTURE) {
            RouteSnapper.SnapResult snap = boardingGeometry.snap(
                    location.getLatitude(), location.getLongitude());
            if (snap.offRoute) {
                lastOffRoute = true;
                trackingQuality = TrackingQuality.OFF_ROUTE;
                departureEvidence.reset();
                stableSpeedEstimator.clear();
                previousLocation = null;
                lastTickElapsedMillis = nowElapsed;
                lastReportedSpeedKmh = 0.0;
                publishSnapshot(false);
                return;
            }
            lastOffRoute = false;
            trackingQuality = TrackingQuality.OK;
            boolean confirmed = departureEvidence.observe(
                    normalizedFix,
                    snap,
                    boardingGeometry,
                    departureConfirmMinMillis,
                    BoardingVerifier.DEFAULT_MIN_DEPARTURE_SPEED_KMH,
                    BoardingVerifier.DEFAULT_MIN_DEPARTURE_DISPLACEMENT_METERS,
                    BoardingVerifier.DEFAULT_MIN_DEPARTURE_PROGRESS_METERS);
            previousLocation = location;
            lastTickElapsedMillis = nowElapsed;
            lastReportedSpeedKmh = sanitizedSpeed;
            lastAcceptedBearingDegrees = bearingDegrees;
            if (confirmed) {
                confirmDeparture(nowMillis);
            } else {
                publishSnapshot(false);
                maybeUpdateNotification();
            }
            return;
        }

        if (journeyStatus != JourneyStatus.ACTIVE) {
            return;
        }

        // Progressive route matching around the previously accepted position.
        if (routeMatcher == null) {
            routeMatcher = new RouteMatcher(routePolyline, stopNodes);
        }
        RouteMatcher.MatchResult match = routeMatcher.match(
                location.getLatitude(),
                location.getLongitude(),
                accuracyMeters,
                sanitizedSpeed,
                location.getTime());

        if (match.status == RouteMatcher.MatchStatus.NO_GEOMETRY) {
            trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
            lastOffRoute = true;
            stableSpeedEstimator.clear();
            previousLocation = null;
            lastTickElapsedMillis = nowElapsed;
            lastReportedSpeedKmh = 0.0;
            lastMatchedStopIndex = -1;
            lastMatchedStopDistanceMeters = Double.NaN;
            publishSnapshot(false);
            return;
        }

        if (match.offRoute || match.status == RouteMatcher.MatchStatus.OFF_ROUTE) {
            // Off-route fixes do not feed progress, stop presence, traffic or ETA calculations.
            trackingQuality = TrackingQuality.OFF_ROUTE;
            lastOffRoute = true;
            stableSpeedEstimator.clear();
            previousLocation = null;
            lastTickElapsedMillis = nowElapsed;
            lastReportedSpeedKmh = 0.0;
            lastMatchedStopIndex = -1;
            lastMatchedStopDistanceMeters = Double.NaN;
            publishSnapshot(false);
            return;
        }
        if (!match.accepted) {
            // REJECTED_BACKWARD or RECOVERY_PENDING: hold current position, do not integrate.
            // RECOVERY_PENDING is a quality state (route recovery confirmation pending), not
            // an off-route rejection, so it maps to TrackingQuality.RECOVERY_PENDING.
            trackingQuality = match.status == RouteMatcher.MatchStatus.RECOVERY_PENDING
                    ? TrackingQuality.RECOVERY_PENDING : TrackingQuality.OK;
            lastOffRoute = false;
            stableSpeedEstimator.clear();
            previousLocation = null;
            lastTickElapsedMillis = nowElapsed;
            lastReportedSpeedKmh = 0.0;
            lastMatchedStopIndex = -1;
            lastMatchedStopDistanceMeters = Double.NaN;
            publishSnapshot(false);
            return;
        }

        lastOffRoute = false;
        trackingQuality = TrackingQuality.OK;

        RouteSnapper.SnapResult snap = match.snap;
        currentDistanceAlongRouteKm = snap.distanceAlongRouteKm;
        currentProgressFraction = snap.progressFraction;
        lastAcceptedAlongRouteMeters = routeMatcher.getLastAlongRouteMeters();
        lastProgressFraction = snap.progressFraction;
        if (!Double.isNaN(bearingDegrees)) {
            lastAcceptedBearingDegrees = bearingDegrees;
        }
        distanceToNextStopMeters = computeDistanceToNextStopMeters(location);

        // Integrate odometer distance only across accepted consecutive fixes.
        if (previousLocation != null) {
            double segDist = GeoMath.haversineMeters(
                    previousLocation.getLatitude(), previousLocation.getLongitude(),
                    location.getLatitude(), location.getLongitude());
            if (segDist > 0.0 && segDist < 500.0) {
                totalDistanceMeters += segDist;
            }
        }
        previousLocation = location;
        lastReportedSpeedKmh = sanitizedSpeed;
        topSpeedKmh = Math.max(topSpeedKmh, sanitizedSpeed);

        long deltaSec = (nowElapsed - lastTickElapsedMillis) / 1000L;
        if (deltaSec <= 0L) {
            publishSnapshot(false);
            return;
        }
        lastTickElapsedMillis = nowElapsed;

        int nearestNodeIndex = snap.nearestStopIndex;
        int nearestIndex = -1;
        Integer nearestRouteIndex = boardingGeometry.routeIndexForNearest(nearestNodeIndex);
        if (nearestRouteIndex != null) {
            nearestIndex = nearestRouteIndex;
        }
        boolean validNearest = nearestIndex >= 0 && nearestIndex < orderedStops.size();
        double distToNearest = validNearest ? snap.distanceToNearestStopMeters : Double.MAX_VALUE;
        lastMatchedStopIndex = validNearest ? nearestIndex : -1;
        lastMatchedStopDistanceMeters = validNearest ? distToNearest : Double.NaN;
        int expectedDwell = validNearest ? expectedDwellSec[nearestIndex] : 0;
        boolean isDestination = validNearest
                && orderedStops.size() > 1
                && nearestIndex == orderedStops.size() - 1;

        double effectiveStopRadius = effectiveStopMatchRadiusMeters(validNearest, nearestIndex);
        boolean insideStop = validNearest && effectiveStopRadius > 0.0
                && distToNearest <= effectiveStopRadius;
        boolean approachingStop = validNearest && distToNearest
                <= Math.max(effectiveStopRadius * 2.5, 150.0);

        TrafficAndHaltAnalyzer.TickContext context = new TrafficAndHaltAnalyzer.TickContext(
                deltaSec,
                sanitizedSpeed,
                distToNearest,
                expectedDwell,
                isDestination,
                insideStop,
                approachingStop,
                false, // vehicleExitConfirmed wired only when ActivityRecognition (Fix 8) is implemented
                TrafficEvidence.NONE);
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis = analyzer.tick(context);

        updateStopPresence(validNearest, nearestIndex, distToNearest, nowMillis);
        recordStableSpeedEvidence(nowMillis, sanitizedSpeed, analysis, insideStop, approachingStop);

        if (insideStopIndex >= 0) {
            if (analysis.activeHaltReason == HaltReason.TRAFFIC_BLOCK
                    || analysis.activeHaltReason == HaltReason.UNEXPECTED_HALT) {
                lastObservedHaltAtStop = analysis.activeHaltReason;
            } else if (analysis.activeHaltReason == HaltReason.BOARDING_DWELL
                    && lastObservedHaltAtStop == HaltReason.NONE) {
                lastObservedHaltAtStop = HaltReason.BOARDING_DWELL;
            }
        }

        if (analysis.state == TripState.ARRIVED) {
            arrivalConfirmationPending = false;
            currentStopIndex = Math.max(0, orderedStops.size() - 1);
            updateLivePrediction(analysis);
            sampleTelemetry(nowMillis, snap, sanitizedSpeed, location,
                    nearestIndex, validNearest, true);
            finalizeSession(SessionEnd.COMPLETED, true);
            return;
        }
        if (analysis.state == TripState.ARRIVAL_PENDING) {
            arrivalConfirmationPending = true;
            sessionNoticeMessage = getString(R.string.timeline_notice_confirm_arrival);
        } else {
            arrivalConfirmationPending = false;
            if (sessionNoticeMessage != null
                    && sessionNoticeMessage.equals(getString(R.string.timeline_notice_confirm_arrival))) {
                sessionNoticeMessage = null;
            }
        }

        updateLivePrediction(analysis);
        sampleTelemetry(nowMillis, snap, sanitizedSpeed, location,
                nearestIndex, validNearest, false);
        maybePersistProgress(nowElapsed, false);
        publishSnapshot(false);
        maybeUpdateNotification();
    }

    /**
     * Processes fixes while a resumed session waits for the first fresh, route-consistent fix.
     * This path never ticks the analyzer, advances distance or logs stops.
     */
    private void handleRecoveryVerificationFix(
            @NonNull Location location, long nowElapsed) {
        if (!sessionActive || finalizing || destroyed || analyzer == null
                || resumeVerifier == null || gpsFixFilter == null
                || boardingGeometry == null || boardingGeometry.mappedNodes.isEmpty()) {
            return;
        }
        double accuracyMeters = location.hasAccuracy()
                ? (double) location.getAccuracy() : Double.NaN;
        double bearingDegrees = location.hasBearing() && !Float.isNaN(location.getBearing())
                ? (double) location.getBearing() : Double.NaN;
        long nowMillis = System.currentTimeMillis();
        boolean hasReportedSpeed = location.hasSpeed()
                && !Float.isNaN(location.getSpeed());
        double rawSpeedKmh = hasReportedSpeed
                ? Math.max(0.0, location.getSpeed() * 3.6) : Double.NaN;
        BoardingVerifier.FixSample fix = new BoardingVerifier.FixSample(
                location.getTime(),
                location.getLatitude(),
                location.getLongitude(),
                accuracyMeters,
                rawSpeedKmh,
                bearingDegrees);
        GpsFixFilter.FilterResult filterResult = gpsFixFilter.observe(fix, nowMillis);
        if (filterResult.status == GpsFixFilter.Status.SIGNAL_GAP) {
            // Long gap between tentative pre-confirmation fixes: restart continuity check
            // from the persisted progress anchor without advancing time or distance.
            if (routeMatcher != null && routeMatcher.isInitialized()) {
                routeMatcher.anchorAt(routeMatcher.getLastAlongRouteMeters(), nowMillis);
                resumeVerifier = new RecoveryResumeVerifier(
                        boardingGeometry,
                        routeMatcher.getLastAlongRouteMeters(),
                        resumeHasPersistedAnchor);
            }
            trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
            sessionNoticeMessage = getString(R.string.recovery_resume_waiting_fresh_fix);
            previousLocation = null;
            lastTickElapsedMillis = nowElapsed;
            publishSnapshot(false);
            maybeUpdateNotification();
            return;
        }
        if (!filterResult.accepted) {
            previousLocation = null;
            lastTickElapsedMillis = nowElapsed;
            trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
            sessionNoticeMessage = getString(R.string.recovery_resume_waiting_fresh_fix);
            publishSnapshot(false);
            maybeUpdateNotification();
            return;
        }
        double sanitizedSpeed = filterResult.derivedSpeedKmh;
        BoardingVerifier.FixSample normalizedFix = new BoardingVerifier.FixSample(
                fix.timestampMillis,
                fix.latitude,
                fix.longitude,
                fix.accuracyMeters,
                sanitizedSpeed,
                bearingDegrees);
        RecoveryResumeVerifier.Result result =
                resumeVerifier.verify(normalizedFix, nowMillis);
        switch (result.status) {
            case ACCEPTED:
                completeRecoveryResume(normalizedFix, location, nowElapsed, result);
                return;
            case WAITING_FOR_FRESH_FIX:
                previousLocation = null;
                lastTickElapsedMillis = nowElapsed;
                trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
                sessionNoticeMessage = getString(R.string.recovery_resume_waiting_fresh_fix);
                publishSnapshot(false);
                maybeUpdateNotification();
                return;
            case PENDING_CONFIRMATION:
                previousLocation = null;
                lastTickElapsedMillis = nowElapsed;
                trackingQuality = TrackingQuality.RECOVERY_PENDING;
                sessionNoticeMessage = getString(R.string.recovery_resume_confirming_position);
                publishSnapshot(false);
                maybeUpdateNotification();
                return;
            case REJECTED_ROUTE:
                clearStopConfirmation();
                abortResumeRecovery(getString(R.string.recovery_resume_route_missing));
                return;
            case REJECTED_OFF_ROUTE:
                clearStopConfirmation();
                abortResumeRecovery(getString(R.string.recovery_resume_off_route));
                return;
            case REJECTED_BACKWARD:
                clearStopConfirmation();
                abortResumeRecovery(getString(R.string.recovery_resume_backward));
                return;
            case REJECTED_OPPOSITE_DIRECTION:
                clearStopConfirmation();
                abortResumeRecovery(getString(R.string.recovery_resume_opposite_direction));
                return;
            default:
                clearStopConfirmation();
                abortResumeRecovery(getString(R.string.recovery_resume_state_unusable));
        }
    }

    /**
     * Confirms continuity on the first fresh resumed fix. The fix anchors subsequent tracking
     * but adds no process-death time or distance, and emits no stop event.
     */
    private void completeRecoveryResume(
            @NonNull BoardingVerifier.FixSample normalizedFix,
            @NonNull Location location,
            long nowElapsed,
            @NonNull RecoveryResumeVerifier.Result result) {
        if (resumeVerifier == null) {
            clearStopConfirmation();
            abortResumeRecovery(getString(R.string.recovery_resume_state_unusable));
            return;
        }
        routeMatcher = resumeVerifier.getRouteMatcher();
        syncProgressFromMatcherAnchor();
        totalDistanceMeters = Math.max(0.0, totalDistanceMeters);
        lastAcceptedLocation = location;
        previousLocation = location;
        lastTickElapsedMillis = nowElapsed;
        lastProgressPersistElapsedMillis = nowElapsed;
        lastReportedSpeedKmh = 0.0;
        if (normalizedFix.hasBearing() && Double.isFinite(normalizedFix.bearingDegrees)) {
            lastAcceptedBearingDegrees = normalizedFix.bearingDegrees;
        }
        if (normalizedFix.hasAccuracy()) {
            lastAcceptedAccuracyMeters = normalizedFix.accuracyMeters;
        }
        consecutiveRejectedFixes = 0;
        gpsAvailable = true;
        lastOffRoute = false;
        trackingQuality = TrackingQuality.OK;
        resumeVerificationPending = false;
        resumeVerifier = null;
        if (paused) {
            journeyStatus = JourneyStatus.PAUSED;
            statusBeforePause = JourneyStatus.ACTIVE;
        }
        recoveryLiveStatus = journeyStatus;
        sessionNoticeMessage = null;
        applyFreshFixStopMatch(result.snap);
        evaluateRecoveredPendingStopChoice(normalizedFix, System.currentTimeMillis());
        persistTripStatusAsync(journeyStatus);
        persistRecoveryState(true);
        publishSnapshot(false);
        updateNotification(true);
    }

    /**
     * Updates the matched stop from the accepted fresh recovery fix without ticking the
     * analyzer or adding any process-death time/distance. This lets a stored pending Stop Trip
     * choice be re-evaluated against the rider's current position.
     */
    private void applyFreshFixStopMatch(@Nullable RouteSnapper.SnapResult snap) {
        if (snap == null || boardingGeometry == null) {
            lastMatchedStopIndex = -1;
            lastMatchedStopDistanceMeters = Double.NaN;
            return;
        }
        Integer routeIndex = boardingGeometry.routeIndexForNearest(snap.nearestStopIndex);
        int nearestIndex = routeIndex != null ? routeIndex : -1;
        boolean valid = nearestIndex >= 0 && nearestIndex < orderedStops.size();
        lastMatchedStopIndex = valid ? nearestIndex : -1;
        lastMatchedStopDistanceMeters = valid ? snap.distanceToNearestStopMeters : Double.NaN;
    }

    /**
     * Re-evaluates a persisted Stop Trip / alighting choice only after the fresh-fix recovery
     * gate accepted the current position. The choice is re-shown only when the same mapped
     * intermediate stop is still supported; otherwise it is cleared with an explanatory notice
     * and tracking continues normally. Alighting is never auto-confirmed.
     */
    private void evaluateRecoveredPendingStopChoice(
            @NonNull BoardingVerifier.FixSample normalizedFix, long nowMillis) {
        PendingStopRecoveryPolicy.PendingRequest request = recoveredPendingStopRequest;
        if (request == null) {
            return;
        }
        String snapshotRouteId = recoveredPendingStopRouteId;
        List<PendingStopRecoveryPolicy.StopInfo> stopInfos =
                new ArrayList<>(orderedStops.size());
        for (StopEntity stop : orderedStops) {
            String name = stop.stopName != null ? stop.stopName.trim() : "";
            if (name.isEmpty()) {
                name = stop.stopId;
            }
            stopInfos.add(new PendingStopRecoveryPolicy.StopInfo(
                    stop.stopId, name, stop.hasCoordinates, stop.coordinateStatus));
        }
        StopAlightDecision.Input freshInput = buildStopAlightInput();
        freshInput.speedKmh = normalizedFix.hasSpeed()
                && Double.isFinite(normalizedFix.speedKmh)
                ? Math.max(0.0, normalizedFix.speedKmh) : 0.0;
        PendingStopRecoveryPolicy.Decision decision =
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        request,
                        snapshotRouteId,
                        routeId,
                        stopInfos,
                        freshInput,
                        nowMillis);
        recoveredPendingStopRequest = null;
        recoveredPendingStopRouteId = null;
        if (decision.canRestore() && decision.request != null) {
            PendingStopRecoveryPolicy.PendingRequest restored = decision.request;
            clearStopConfirmation();
            pendingStopRequestMillis = restored.requestMillis;
            stopConfirmationPending = true;
            if (restored.alightCandidate
                    && restored.alightStopIndex >= 0
                    && restored.alightStopIndex < orderedStops.size()) {
                StopEntity stop = orderedStops.get(restored.alightStopIndex);
                pendingAlightCandidate = true;
                pendingAlightStopIndex = restored.alightStopIndex;
                pendingAlightStopId = stop.stopId;
                String name = stop.stopName != null ? stop.stopName.trim() : "";
                pendingAlightStopName = name.isEmpty() ? stop.stopId : name;
            } else {
                pendingAlightCandidate = false;
                pendingAlightStopIndex = -1;
                pendingAlightStopId = null;
                pendingAlightStopName = null;
            }
        } else if (decision.outcome == PendingStopRecoveryPolicy.Outcome.DISCARDED) {
            clearStopConfirmation();
            sessionNoticeMessage = getString(R.string.timeline_notice_pending_stop_cleared);
        }
    }

    /**
     * Distance from the current accepted position to the next upcoming mapped stop, or NaN when
     * no upcoming stop with coordinates exists. Only mapped stops participate.
     */
    private double computeDistanceToNextStopMeters(@NonNull Location location) {
        int start = currentStopIndex >= 0 ? currentStopIndex + 1 : 0;
        double best = Double.NaN;
        for (int i = start; i < orderedStops.size(); i++) {
            StopEntity stop = orderedStops.get(i);
            if (!StopCoordinatePolicy.isGpsMatchTarget(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus)) {
                continue;
            }
            double d = GeoMath.haversineMeters(
                    location.getLatitude(), location.getLongitude(),
                    stop.latitude, stop.longitude);
            if (Double.isNaN(best) || d < best) {
                best = d;
            }
        }
        return best;
    }

    private void setJourneyStatus(@NonNull JourneyStatus status, boolean persist) {
        if (journeyStatus == status) {
            return;
        }
        journeyStatus = status;
        if (persist) {
            persistTripStatusAsync(status);
        }
        persistRecoveryState(false);
    }

    private void persistTripStatusAsync(@NonNull JourneyStatus status) {
        final long tripIdSnapshot = tripId;
        if (tripIdSnapshot <= 0L) {
            return;
        }
        final JourneyStatus statusSnapshot = status;
        final String boardingStopSnapshot = boardingStopId;
        final String routeOriginSnapshot = routeOriginStopId;
        final Long boardingStandSnapshot = boardingStandReachedMillis;
        final Long actualBoardingSnapshot = actualBoardingMillis;
        final Long observedOriginSnapshot = observedOriginDepartureMillis;
        final Long inferredOriginSnapshot = inferredOriginDepartureMillis;
        executors.diskIO().execute(() -> {
            TripEntity existing = db.tripDao().getByIdSync(tripIdSnapshot);
            if (existing != null && existing.getEffectiveStatus() != JourneyStatus.COMPLETED
                    && existing.getEffectiveStatus() != JourneyStatus.CANCELLED) {
                existing.journeyStatus = statusSnapshot;
                if (routeOriginSnapshot != null) {
                    existing.routeOriginStopId = routeOriginSnapshot;
                }
                if (boardingStopSnapshot != null) {
                    existing.boardingStopId = boardingStopSnapshot;
                    existing.startStopId = boardingStopSnapshot;
                }
                if (boardingStandSnapshot != null) {
                    existing.boardingStandReachedMillis = boardingStandSnapshot;
                }
                if (actualBoardingSnapshot != null) {
                    existing.actualBoardingMillis = actualBoardingSnapshot;
                }
                if (observedOriginSnapshot != null) {
                    existing.observedOriginDepartureMillis = observedOriginSnapshot;
                }
                if (inferredOriginSnapshot != null) {
                    existing.inferredOriginDepartureMillis = inferredOriginSnapshot;
                }
                db.tripDao().update(existing);
            }
        });
    }

    private void updateLivePrediction(@Nullable TrafficAndHaltAnalyzer.AnalysisSnapshot analysis) {
        refreshLiveProjection(analysis, System.currentTimeMillis());
    }

    /**
     * Records a speed sample for live projection only when the fix is part of sustained, healthy
     * forward movement away from stops. Stop approach/dwell, halts, pauses, low quality and route
     * recovery clear the rolling window so stale speed never distorts remaining-route forecasts.
     */
    private void recordStableSpeedEvidence(
            long nowMillis,
            double speedKmh,
            @Nullable TrafficAndHaltAnalyzer.AnalysisSnapshot analysis,
            boolean insideStop,
            boolean approachingStop) {
        boolean qualityOk = trackingQuality == TrackingQuality.OK
                && gpsAvailable
                && !paused
                && !lastOffRoute
                && journeyStatus == JourneyStatus.ACTIVE;
        boolean movingState = analysis != null
                && (analysis.state == TripState.MOVING
                || analysis.state == TripState.APPROACHING_STOP);
        boolean eligible = qualityOk
                && movingState
                && !insideStop
                && !approachingStop
                && !arrivalConfirmationPending
                && Double.isFinite(speedKmh)
                && speedKmh >= StableSpeedEstimator.MIN_SPEED_KMH
                && speedKmh <= StableSpeedEstimator.MAX_PLAUSIBLE_SPEED_KMH;
        if (!eligible) {
            stableSpeedEstimator.clear();
            return;
        }
        stableSpeedEstimator.record(nowMillis, speedKmh, true);
    }

    @NonNull
    private LiveEtaProjection.Result refreshLiveProjection(
            @Nullable TrafficAndHaltAnalyzer.AnalysisSnapshot analysis,
            long nowMillis) {
        LiveEtaProjection.Result result = computeLiveProjection(analysis, nowMillis);
        if (!result.stops.isEmpty() && result.destinationArrivalMillis > 0L) {
            livePredictedArrivalMillis = result.destinationArrivalMillis;
            predictionSource = result.destinationSource;
            predictionConfidence = result.destinationConfidence;
        }
        return result;
    }

    @NonNull
    private LiveEtaProjection.Result computeLiveProjection(
            @Nullable TrafficAndHaltAnalyzer.AnalysisSnapshot analysis,
            long nowMillis) {
        int count = Math.min(orderedStops.size(), orderedRouteStops.size());
        if (count <= 0 || predictedReachMillis.length < count
                || predictedLeaveMillis.length < count) {
            return LiveEtaProjection.Result.empty();
        }
        long referenceMillis = baselineReferenceMillis > 0L
                ? baselineReferenceMillis
                : (requestedAtMillis > 0L ? requestedAtMillis : nowMillis);
        LocalDateTime departure = Instant.ofEpochMilli(referenceMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime();

        LiveEtaProjection.Input input = new LiveEtaProjection.Input();
        input.nowMillis = nowMillis;
        input.baselineReferenceMillis = referenceMillis;
        input.serviceClass = serviceClass != null ? serviceClass : ServiceClass.ORD;
        input.dayOfWeek = departure.getDayOfWeek().getValue();
        input.departureMinuteOfDay = departure.getHour() * 60 + departure.getMinute();

        List<LiveEtaProjection.StopSpec> specs = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            StopEntity stop = orderedStops.get(i);
            RouteStopEntity routeStop = orderedRouteStops.get(i);
            int dwell = i < expectedDwellSec.length ? expectedDwellSec[i] : 0;
            specs.add(new LiveEtaProjection.StopSpec(
                    i,
                    stop.stopId,
                    stop.stopType,
                    stop.isFareStage,
                    dwell,
                    routeStop.mapBaselineOffsetSec,
                    routeStop.distanceFromOriginKm));
        }
        input.stops = specs;
        input.initialExpectedReachMillis = predictedReachMillis;
        input.initialExpectedLeaveMillis = predictedLeaveMillis;
        input.observedReachMillis = actualReachLoggedMillis;
        input.observedLeaveMillis = actualLeaveLoggedMillis;
        input.passageInferred = passageInferred;
        input.currentStopIndex = currentStopIndex;
        input.progressFraction = currentProgressFraction;
        input.distanceAlongRouteKm = currentDistanceAlongRouteKm;
        input.routeLengthMeters = routeMatcher != null
                ? routeMatcher.getTotalLengthMeters() : 0.0;
        input.setSpeedEvidence(stableSpeedEstimator.snapshot(nowMillis));

        boolean isPaused = paused || journeyStatus == JourneyStatus.PAUSED;
        boolean lowQuality = !gpsAvailable || trackingQuality != TrackingQuality.OK;
        input.lowQuality = lowQuality;
        input.paused = isPaused;
        input.insideStop = insideStopIndex >= 0;
        input.movementContextEligible = !isPaused
                && !lowQuality
                && journeyStatus == JourneyStatus.ACTIVE
                && analysis != null
                && (analysis.state == TripState.MOVING
                || analysis.state == TripState.APPROACHING_STOP);
        input.historicalSamples = historicalSamples;
        return LiveEtaProjection.project(input);
    }

    private void sampleTelemetry(
            long nowMillis,
            @NonNull RouteSnapper.SnapResult snap,
            double speedKmh,
            @NonNull Location location,
            int nearestIndex,
            boolean validNearest,
            boolean force) {
        if (tripId <= 0L) {
            return;
        }
        if (!telemetrySampler.shouldSample(
                nowMillis, snap.distanceAlongRouteKm, speedKmh, nearestIndex, force)) {
            return;
        }
        final Long evaluatedTripId = tripId;
        final Double accuracy = location.hasAccuracy() ? (double) location.getAccuracy() : null;
        final Double bearing = location.hasBearing() ? (double) location.getBearing() : null;
        final String nearestStopId = validNearest ? orderedStops.get(nearestIndex).stopId : null;
        final TripTelemetrySampleEntity sample = new TripTelemetrySampleEntity(
                evaluatedTripId,
                nowMillis,
                Math.max(0.0, snap.distanceAlongRouteKm),
                Math.max(0.0, Math.min(1.0, snap.progressFraction)),
                Math.max(0.0, speedKmh),
                accuracy,
                bearing,
                nearestStopId,
                snap.currentSegmentIndex);
        executors.diskIO().execute(() -> db.tripTelemetryDao().insert(sample));
    }

    private void maybePersistProgress(long nowElapsed, boolean force) {
        if (!force && lastProgressPersistElapsedMillis > 0L
                && nowElapsed - lastProgressPersistElapsedMillis < PROGRESS_PERSIST_THROTTLE_MS) {
            return;
        }
        lastProgressPersistElapsedMillis = nowElapsed;
        persistRecoveryState(false);
        persistTripProgressAsync();
    }

    private void persistTripProgressAsync() {
        final long tripIdSnapshot = tripId;
        if (tripIdSnapshot <= 0L) {
            return;
        }
        final JourneyStatus statusSnapshot = journeyStatus;
        final long movingSec = analyzer != null ? analyzer.getTotalMovingSec() : 0L;
        final long dwellSec = analyzer != null ? analyzer.getTotalStopDwellSec() : 0L;
        final long trafficSec = analyzer != null ? analyzer.getTotalTrafficDelaySec() : 0L;
        final long unexpectedHaltSec = analyzer != null ? analyzer.getTotalUnexpectedHaltSec() : 0L;
        final long slowCongestionSec = analyzer != null ? analyzer.getTotalSlowCongestionSec() : 0L;
        final long livePredictedSnapshot = livePredictedArrivalMillis;
        final EtaEstimateSource sourceSnapshot = predictionSource;
        final double confidenceSnapshot = predictionConfidence;
        final long boardingStandSnapshot = boardingStandReachedMillis != null
                ? boardingStandReachedMillis : 0L;
        final boolean hasBoardingStand = boardingStandReachedMillis != null;
        executors.diskIO().execute(() -> {
            TripEntity existing = db.tripDao().getByIdSync(tripIdSnapshot);
            if (existing == null
                    || existing.getEffectiveStatus() == JourneyStatus.COMPLETED
                    || existing.getEffectiveStatus() == JourneyStatus.CANCELLED) {
                return;
            }
            existing.journeyStatus = statusSnapshot;
            existing.totalMovingSec = movingSec;
            existing.totalStopDwellSec = dwellSec;
            existing.totalTrafficDelaySec = trafficSec;
            existing.totalUnexpectedHaltSec = unexpectedHaltSec;
            existing.totalSlowCongestionSec = slowCongestionSec;
            existing.livePredictedArrivalMillis = livePredictedSnapshot > 0L
                    ? livePredictedSnapshot : null;
            existing.predictionSource = sourceSnapshot;
            existing.predictionConfidence = confidenceSnapshot;
            if (hasBoardingStand) {
                existing.boardingStandReachedMillis = boardingStandSnapshot;
            }
            db.tripDao().update(existing);
        });
    }

    private void persistRecoveryState(boolean immediate) {
        if (tripId <= 0L && (routeId == null || routeId.trim().isEmpty())) {
            return;
        }
        TrackingRecoveryStore.RecoveryState state = new TrackingRecoveryStore.RecoveryState();
        state.tripId = tripId;
        state.routeId = routeId;
        state.serviceClass = serviceClass.name();
        state.operator = operator.name();
        state.busId = busId;
        boolean resumeStillVerifying = recoverySession && resumeVerificationPending;
        state.journeyStatus = resumeStillVerifying
                ? JourneyStatus.INTERRUPTED.name() : journeyStatus.name();
        state.liveJourneyStatus = journeyStatus.isRecoverable()
                ? journeyStatus.name()
                : (recoveryLiveStatus != null && recoveryLiveStatus.isRecoverable()
                ? recoveryLiveStatus.name() : null);
        state.requestedAtMillis = requestedAtMillis;
        state.boardingStopId = boardingStopId;
        state.routeOriginStopId = routeOriginStopId;
        state.boardingStandReachedMillis = boardingStandReachedMillis;
        state.actualBoardingMillis = actualBoardingMillis;
        state.observedOriginDepartureMillis = observedOriginDepartureMillis;
        state.inferredOriginDepartureMillis = inferredOriginDepartureMillis;
        state.noticeMessage = sessionNoticeMessage;
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        state.movingSec = analysis != null ? analysis.totalMovingSec : 0L;
        state.dwellSec = analysis != null ? analysis.totalStopDwellSec : 0L;
        state.trafficSec = analysis != null ? analysis.totalTrafficDelaySec : 0L;
        state.unexpectedHaltSec = analysis != null ? analysis.getTotalUnexpectedHaltSec() : 0L;
        state.slowCongestionSec = analysis != null ? analysis.getTotalSlowCongestionSec() : 0L;
        state.accumulatedDelaySec = computeAccumulatedDelaySec(
                state.movingSec,
                state.dwellSec,
                state.trafficSec,
                state.unexpectedHaltSec);
        state.currentStopIndex = currentStopIndex;
        state.speedKmh = paused ? 0.0 : lastReportedSpeedKmh;
        state.topSpeedKmh = topSpeedKmh;
        state.distanceKm = totalDistanceMeters / 1000.0;
        state.distanceAlongRouteKm = currentDistanceAlongRouteKm;
        state.progressFraction = currentProgressFraction;
        state.distanceTravelledMeters = totalDistanceMeters;
        state.distanceToNextStopMeters = distanceToNextStopMeters;
        state.bearingDegrees = lastAcceptedBearingDegrees;
        state.paused = paused;
        state.arrivalConfirmationPending = arrivalConfirmationPending;
        state.trackingQuality = trackingQuality != null ? trackingQuality.name() : null;
        TrafficAndHaltAnalyzer.RestoreState exported =
                analyzer != null ? analyzer.exportState() : null;
        state.tripState = exported != null
                ? exported.currentState.name() : TripState.WAITING.name();
        if (exported != null) {
            state.currentHaltDurationSec = exported.currentHaltDurationSec;
            state.currentStopDwellSec = exported.currentStopDwellSec;
            state.destinationStationarySec = exported.destinationStationarySec;
            state.slowMovingSec = exported.slowMovingSec;
            state.stationaryWarningActive = exported.stationaryWarningActive;
            state.activeHaltReason = exported.activeHaltReason.name();
            state.destinationContext = exported.destinationContext;
            state.lastMovingState = exported.lastMovingState.name();
        } else {
            state.lastMovingState = null;
            state.activeHaltReason = null;
        }
        state.lastAcceptedAlongRouteMeters = lastAcceptedAlongRouteMeters;
        state.insideStopIndex = insideStopIndex;
        state.lastReachedStopIndex = lastReachedStopIndex;
        state.boardingStopIndex = boardingStopIndex;
        state.lastObservedHaltAtStop = lastObservedHaltAtStop.name();
        state.lastLeaveMovingSec = lastLeaveMovingSec;
        state.lastLeaveTrafficSec = lastLeaveTrafficSec;
        state.lastLeaveUnexpectedSec = lastLeaveUnexpectedSec;
        state.lastLeaveStopMillis = lastLeaveStopMillis;
        writePendingStopRequestToRecoveryState(
                state,
                stopConfirmationPending,
                pendingAlightCandidate,
                pendingAlightStopIndex,
                pendingAlightStopId,
                pendingAlightStopName,
                pendingStopRequestMillis,
                recoveredPendingStopRequest);
        Location lastKnown = lastAcceptedLocation != null
                ? lastAcceptedLocation : previousLocation;
        if (lastKnown != null) {
            state.hasLastLocation = true;
            state.lastLatitude = lastKnown.getLatitude();
            state.lastLongitude = lastKnown.getLongitude();
            state.lastLocationTimestampMillis = lastKnown.getTime();
        }
        if (immediate) {
            TrackingRecoveryStore.saveImmediately(this, state);
        } else {
            TrackingRecoveryStore.save(this, state);
        }
    }

    /**
     * Writes the service's live or recovery-verification pending Stop Trip request into a
     * recovery snapshot. Kept package-visible so instrumentation tests verify the exact
     * persistence wiring used during process death and recovery verification.
     */
    static void writePendingStopRequestToRecoveryState(
            @NonNull TrackingRecoveryStore.RecoveryState state,
            boolean stopConfirmationPending,
            boolean pendingAlightCandidate,
            int pendingAlightStopIndex,
            @Nullable String pendingAlightStopId,
            @Nullable String pendingAlightStopName,
            long pendingStopRequestMillis,
            @Nullable PendingStopRecoveryPolicy.PendingRequest recoveredPendingRequest) {
        PendingStopRecoveryPolicy.PendingRequest pendingStopRequest = null;
        if (stopConfirmationPending) {
            pendingStopRequest = pendingAlightCandidate
                    ? PendingStopRecoveryPolicy.PendingRequest.alight(
                    pendingAlightStopIndex,
                    pendingAlightStopId,
                    pendingAlightStopName,
                    pendingStopRequestMillis)
                    : PendingStopRecoveryPolicy.PendingRequest.generic(
                    pendingStopRequestMillis);
        } else if (recoveredPendingRequest != null) {
            pendingStopRequest = recoveredPendingRequest;
        }
        PendingStopRecoveryPolicy.writeToSnapshot(state, pendingStopRequest);
    }

    /**
     * Effective stop radius for the matched stop: mapped stops use the configured radius,
     * approximate anchors use a widened tolerance, and conflict/unresolved stops are never
     * match targets. Returns {@code 0.0} when the stop must not trigger presence detection.
     */
    private double effectiveStopMatchRadiusMeters(boolean validNearest, int nearestIndex) {
        if (!validNearest || nearestIndex < 0 || nearestIndex >= orderedStops.size()) {
            return 0.0;
        }
        StopEntity stop = orderedStops.get(nearestIndex);
        if (stop == null) {
            return 0.0;
        }
        return StopCoordinatePolicy.matchRadiusMeters(
                stop.hasCoordinates,
                stop.latitude,
                stop.longitude,
                stop.coordinateStatus,
                stopRadiusMeters);
    }

    private void updateStopPresence(
            boolean validNearest,
            int nearestIndex,
            double distToNearest,
            long nowMillis) {
        double effectiveRadius = effectiveStopMatchRadiusMeters(validNearest, nearestIndex);
        boolean insideAny = validNearest && effectiveRadius > 0.0
                && distToNearest <= effectiveRadius;
        if (insideAny) {
            if (insideStopIndex == nearestIndex) {
                currentStopIndex = nearestIndex;
            } else if (insideStopIndex >= 0) {
                leaveStop(insideStopIndex, nowMillis);
                insideStopIndex = -1;
                reachStop(nearestIndex, nowMillis);
            } else if (nearestIndex > lastReachedStopIndex) {
                reachStop(nearestIndex, nowMillis);
            }
        } else if (insideStopIndex >= 0) {
            leaveStop(insideStopIndex, nowMillis);
            insideStopIndex = -1;
        }

        if (insideStopIndex >= 0) {
            currentStopIndex = insideStopIndex;
        } else if (lastReachedStopIndex >= 0) {
            currentStopIndex = Math.min(lastReachedStopIndex + 1, orderedStops.size() - 1);
        } else if (validNearest) {
            currentStopIndex = Math.min(Math.max(0, nearestIndex), orderedStops.size() - 1);
        }
    }

    private void reachStop(int stopIndex, long nowMillis) {
        if (stopIndex < 0 || stopIndex >= orderedStops.size()) {
            return;
        }
        if (stopIndex < actualReachLoggedMillis.length
                && actualReachLoggedMillis[stopIndex] > 0L) {
            // Dedup: this stop was already logged (observed or inferred).
            insideStopIndex = stopIndex;
            lastReachedStopIndex = Math.max(lastReachedStopIndex, stopIndex);
            currentStopIndex = stopIndex;
            lastObservedHaltAtStop = HaltReason.NONE;
            return;
        }
        // A GPS jump can skip intermediate stops; their passages are inferred from
        // surrounding accepted progress and are never treated as observed evidence.
        int firstUnlogged = Math.max(lastReachedStopIndex + 1,
                boardingStopIndex >= 0 ? boardingStopIndex + 1 : 0);
        if (firstUnlogged < stopIndex) {
            inferSkippedStops(firstUnlogged, stopIndex, nowMillis);
        }
        stableSpeedEstimator.clear();
        // Capture the live projection just before marking this stop reached so the stored
        // live prediction stays separate from both the service-class baseline and actual time.
        long projectedReach = nowMillis;
        long projectedLeave = nowMillis;
        LiveEtaProjection.Result projection = computeLiveProjection(
                analyzer != null ? analyzer.snapshot() : null, nowMillis);
        if (stopIndex < projection.stops.size()) {
            LiveEtaProjection.StopProjection stopProjection = projection.stops.get(stopIndex);
            if (stopProjection.liveReachMillis > 0L) {
                projectedReach = stopProjection.liveReachMillis;
            }
            if (stopProjection.liveLeaveMillis > 0L) {
                projectedLeave = stopProjection.liveLeaveMillis;
            }
        }
        if (projectedLeave < projectedReach) {
            projectedLeave = projectedReach;
        }
        insideStopIndex = stopIndex;
        lastReachedStopIndex = Math.max(lastReachedStopIndex, stopIndex);
        currentStopIndex = stopIndex;
        lastObservedHaltAtStop = HaltReason.NONE;
        if (stopIndex < actualReachLoggedMillis.length) {
            actualReachLoggedMillis[stopIndex] = nowMillis;
            passageInferred[stopIndex] = false;
        }

        StopEntity stop = orderedStops.get(stopIndex);
        // Cell IDs are intentionally not collected. The observedCellId column stays nullable
        // for schema compatibility with existing local databases.
        String cellId = null;
        long movingNow = analyzer != null ? analyzer.getTotalMovingSec() : lastLeaveMovingSec;
        long trafficNow = analyzer != null ? analyzer.getTotalTrafficDelaySec() : lastLeaveTrafficSec;
        long unexpectedNow = analyzer != null ? analyzer.getTotalUnexpectedHaltSec()
                : lastLeaveUnexpectedSec;
        long segmentMovingSec = Math.max(0L, movingNow - lastLeaveMovingSec);
        long segmentTrafficSec = Math.max(0L, trafficNow - lastLeaveTrafficSec);
        long segmentUnexpectedSec = Math.max(0L, unexpectedNow - lastLeaveUnexpectedSec);
        long predictedReach = stopIndex < predictedReachMillis.length
                ? predictedReachMillis[stopIndex] : nowMillis;
        long predictedLeave = stopIndex < predictedLeaveMillis.length
                ? predictedLeaveMillis[stopIndex] : nowMillis;

        Long initialBaselineReach = (stopIndex < baselineReachMillis.length
                && baselineReachMillis[stopIndex] > 0L)
                ? baselineReachMillis[stopIndex] : null;
        long segmentDelayEstimateSec = Math.max(0L, (nowMillis - predictedReach) / 1000L);
        Long livePredictedReach = projectedReach > 0L ? projectedReach : predictedReach;
        Long livePredictedLeave = projectedLeave > 0L ? projectedLeave : predictedLeave;

        StopTimeLogEntity entity = new StopTimeLogEntity(
                tripId,
                stop.stopId,
                predictedReach,
                predictedLeave,
                initialBaselineReach,
                livePredictedReach,
                livePredictedLeave,
                nowMillis,
                0L,
                segmentMovingSec,
                segmentTrafficSec,
                segmentDelayEstimateSec,
                segmentUnexpectedSec,
                0L,
                HaltReason.NONE,
                cellId,
                false,
                false,
                "OBSERVED",
                stop.stopName,
                StopCodeRules.normalizeCode(stop.stopCode, stop.stopType),
                stop.stopType != null ? stop.stopType.name() : null
        );

        StopLogHandle handle = new StopLogHandle();
        handle.stopIndex = stopIndex;
        handle.entity = entity;
        activeStopLog = handle;

        final StopTimeLogEntity insertCopy = copyLogEntity(entity);
        executors.diskIO().execute(() -> {
            long insertedId = db.stopTimeLogDao().insert(insertCopy);
            handle.logId = insertedId;
        });
    }

    /**
     * Creates logs for stops whose passages were skipped by a GPS jump, and records the
     * stops as inferred so historical learning never treats them as observed evidence.
     */
    private void inferSkippedStops(int fromIndex, int toIndexExclusive, long nowMillis) {
        if (toIndexExclusive <= fromIndex || fromIndex < 0
                || toIndexExclusive > orderedStops.size()) {
            return;
        }
        int lastIndex = toIndexExclusive - 1;
        long startTime = inferenceStartTimeMillis(nowMillis);
        for (int i = fromIndex; i <= lastIndex; i++) {
            // Dedup: stops that already have logged evidence are never overwritten.
            if (i < actualReachLoggedMillis.length
                    && actualReachLoggedMillis[i] > 0L) {
                continue;
            }
            double fraction = skippedPassageFraction(i, fromIndex, toIndexExclusive);
            long reachMillis = clampTime(
                    interpolateTime(startTime, nowMillis, fraction), startTime, nowMillis);
            long expectedDwell = i < expectedDwellSec.length ? expectedDwellSec[i] : 0L;
            long leaveMillis = Math.min(nowMillis, reachMillis + expectedDwell * 1000L);
            if (leaveMillis < reachMillis) {
                leaveMillis = reachMillis;
            }
            createInferredStopLog(i, reachMillis, leaveMillis);
        }
    }

    private long interpolateTime(long startTime, long endTime, double fraction) {
        return (long) Math.round(
                startTime + (endTime - startTime) * Math.max(0.0, Math.min(1.0, fraction)));
    }

    private long clampTime(long value, long min, long max) {
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }

    private double skippedPassageFraction(int stopIndex, int fromIndex, int toIndexExclusive) {
        long anchorOffset = routeOffsetSec(fromIndex - 1);
        long lastOffset = routeOffsetSec(toIndexExclusive - 1);
        long span = lastOffset - anchorOffset;
        if (span <= 0L) {
            return (double) (stopIndex - fromIndex)
                    / Math.max(1L, (long) (toIndexExclusive - fromIndex - 1));
        }
        double offset = routeOffsetSec(stopIndex) - anchorOffset;
        return Math.max(0.0, Math.min(1.0, offset / (double) span));
    }

    private long routeOffsetSec(int index) {
        if (index < 0 || index >= orderedRouteStops.size()) {
            return 0L;
        }
        RouteStopEntity routeStop = orderedRouteStops.get(index);
        return routeStop != null ? routeStop.mapBaselineOffsetSec : 0L;
    }

    private long inferenceStartTimeMillis(long fallbackMillis) {
        if (lastLeaveStopMillis > 0L) {
            return lastLeaveStopMillis;
        }
        if (actualBoardingMillis != null) {
            return actualBoardingMillis;
        }
        if (observedOriginDepartureMillis != null) {
            return observedOriginDepartureMillis;
        }
        if (inferredOriginDepartureMillis != null) {
            return inferredOriginDepartureMillis;
        }
        if (baselineReferenceMillis > 0L) {
            return baselineReferenceMillis;
        }
        return fallbackMillis - 1_000L;
    }

    private void createInferredStopLog(int stopIndex, long reachMillis, long leaveMillis) {
        if (stopIndex < 0 || stopIndex >= orderedStops.size()) {
            return;
        }
        if (stopIndex < actualReachLoggedMillis.length) {
            actualReachLoggedMillis[stopIndex] = reachMillis;
            passageInferred[stopIndex] = true;
        }
        StopEntity stop = orderedStops.get(stopIndex);
        String cellId = null;
        long predictedReach = stopIndex < predictedReachMillis.length
                ? predictedReachMillis[stopIndex] : reachMillis;
        long predictedLeave = stopIndex < predictedLeaveMillis.length
                ? predictedLeaveMillis[stopIndex] : leaveMillis;
        Long initialBaselineReach = (stopIndex < baselineReachMillis.length
                && baselineReachMillis[stopIndex] > 0L)
                ? baselineReachMillis[stopIndex] : null;
        long segmentDelayEstimateSec = Math.max(0L, (reachMillis - predictedReach) / 1000L);
        long dwellSec = Math.max(0L, (leaveMillis - reachMillis) / 1000L);
        StopTimeLogEntity entity = new StopTimeLogEntity(
                tripId,
                stop.stopId,
                predictedReach,
                predictedLeave,
                initialBaselineReach,
                null,
                null,
                reachMillis,
                leaveMillis,
                0L,
                0L,
                segmentDelayEstimateSec,
                0L,
                dwellSec,
                HaltReason.NONE,
                cellId,
                false,
                true,
                "INFERRED_PASSAGE",
                stop.stopName,
                StopCodeRules.normalizeCode(stop.stopCode, stop.stopType),
                stop.stopType != null ? stop.stopType.name() : null
        );
        executors.diskIO().execute(() -> db.stopTimeLogDao().insert(entity));
    }

    private void leaveStop(int stopIndex, long nowMillis) {
        StopLogHandle handle = activeStopLog;
        activeStopLog = null;
        HaltReason reason = lastObservedHaltAtStop;
        lastObservedHaltAtStop = HaltReason.NONE;

        long leaveMovingSec = analyzer != null ? analyzer.getTotalMovingSec() : lastLeaveMovingSec;
        long leaveTrafficSec = analyzer != null ? analyzer.getTotalTrafficDelaySec() : lastLeaveTrafficSec;
        long leaveUnexpectedSec = analyzer != null ? analyzer.getTotalUnexpectedHaltSec() : lastLeaveUnexpectedSec;

        if (handle == null || handle.stopIndex != stopIndex) {
            lastLeaveMovingSec = leaveMovingSec;
            lastLeaveTrafficSec = leaveTrafficSec;
            lastLeaveUnexpectedSec = leaveUnexpectedSec;
            return;
        }

        final StopTimeLogEntity updateEntity = copyLogEntity(handle.entity);
        updateEntity.actualLeaveMillis = nowMillis;
        if (stopIndex < actualLeaveLoggedMillis.length) {
            actualLeaveLoggedMillis[stopIndex] = nowMillis;
        }
        updateEntity.haltReason = reason;
        long reach = updateEntity.actualReachMillis;
        if (nowMillis > reach && reach > 0L) {
            updateEntity.dwellSec = (nowMillis - reach) / 1000L;
        }
        updateEntity.segmentUnexpectedHaltSec = Math.max(0L, leaveUnexpectedSec - lastLeaveUnexpectedSec);
        updateEntity.segmentTrafficDelaySec = Math.max(0L, leaveTrafficSec - lastLeaveTrafficSec);
        final StopLogHandle handleRef = handle;
        executors.diskIO().execute(() -> {
            long id = handleRef.logId;
            if (id > 0) {
                updateEntity.logId = id;
                db.stopTimeLogDao().update(updateEntity);
            } else {
                long insertedId = db.stopTimeLogDao().insert(updateEntity);
                updateEntity.logId = insertedId;
            }
        });

        lastLeaveMovingSec = leaveMovingSec;
        lastLeaveTrafficSec = leaveTrafficSec;
        lastLeaveUnexpectedSec = leaveUnexpectedSec;
        lastLeaveStopMillis = nowMillis;
    }

    private static StopTimeLogEntity copyLogEntity(@NonNull StopTimeLogEntity source) {
        StopTimeLogEntity copy = new StopTimeLogEntity(
                source.tripId,
                source.stopId,
                source.predictedReachMillis,
                source.predictedLeaveMillis,
                source.initialBaselineReachMillis,
                source.livePredictedReachMillis,
                source.livePredictedLeaveMillis,
                source.actualReachMillis,
                source.actualLeaveMillis,
                source.segmentMovingSec,
                source.segmentTrafficDelaySec,
                source.segmentDelayEstimateSec,
                source.segmentUnexpectedHaltSec,
                source.dwellSec,
                source.haltReason,
                source.observedCellId,
                source.isManuallyEdited,
                source.isPassageInferred,
                source.timingSource,
                source.stopNameSnapshot,
                source.stopCodeSnapshot,
                source.stopTypeSnapshot
        );
        copy.logId = source.logId;
        return copy;
    }

    // ---------------------------------------------------------------------
    // Snapshots
    // ---------------------------------------------------------------------

    private TripState displayTripState(@Nullable TrafficAndHaltAnalyzer.AnalysisSnapshot analysis) {
        if (resumeVerificationPending) {
            return TripState.WAITING;
        }
        if (journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION
                || journeyStatus == JourneyStatus.WAITING_AT_ORIGIN
                || journeyStatus == JourneyStatus.WAITING_FOR_DEPARTURE) {
            return TripState.WAITING;
        }
        return analysis != null ? analysis.state : TripState.WAITING;
    }

    private void publishSnapshot(boolean finalized) {
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        TripState state = displayTripState(analysis);
        long movingSec = analysis != null ? analysis.totalMovingSec : 0L;
        long dwellSec = analysis != null ? analysis.totalStopDwellSec : 0L;
        long trafficSec = analysis != null ? analysis.totalTrafficDelaySec : 0L;
        long haltDurationSec = analysis != null ? analysis.currentHaltDurationSec : 0L;
        boolean stationaryWarning = analysis != null && analysis.stationaryWarningActive;
        HaltReason activeHaltReason = analysis != null ? analysis.activeHaltReason : HaltReason.NONE;

        boolean resumeVerifying = recoverySession && resumeVerificationPending;
        JourneyStatus effectiveStatus = resumeVerifying
                ? JourneyStatus.PENDING_LOCATION_VERIFICATION : journeyStatus;
        boolean tracking = sessionInitialized && !finalized && !resumeVerifying
                && (journeyStatus == JourneyStatus.ACTIVE
                || journeyStatus == JourneyStatus.PAUSED);
        boolean snapshotPaused = tracking && paused;
        double speedKmh = snapshotPaused || !tracking ? 0.0 : lastReportedSpeedKmh;

        long unexpectedHaltSec = analysis != null ? analysis.getTotalUnexpectedHaltSec() : 0L;
        long slowCongestionSec = analysis != null ? analysis.getTotalSlowCongestionSec() : 0L;
        long delaySec = computeAccumulatedDelaySec(movingSec, dwellSec, trafficSec,
                unexpectedHaltSec);

        TrackingSessionStore.LiveSnapshot snapshot = new TrackingSessionStore.LiveSnapshot(
                routeId,
                tracking,
                snapshotPaused,
                state,
                speedKmh,
                currentStopIndex,
                delaySec,
                movingSec,
                dwellSec,
                trafficSec,
                haltDurationSec,
                stationaryWarning,
                activeHaltReason,
                lastOffRoute,
                topSpeedKmh,
                totalDistanceMeters / 1000.0,
                tripId,
                effectiveStatus,
                finalized,
                System.currentTimeMillis(),
                sessionNoticeMessage != null ? sessionNoticeMessage : "",
                originDepartureAnchorMillis(),
                currentDistanceAlongRouteKm,
                currentProgressFraction,
                totalDistanceMeters,
                Math.max(0.0, getRemainingDistanceMeters()),
                distanceToNextStopMeters,
                lastAcceptedBearingDegrees,
                currentStopId(),
                nextStopId(),
                trackingQuality,
                arrivalConfirmationPending,
                unexpectedHaltSec,
                slowCongestionSec,
                buildLiveStopSnapshots(),
                gpsAvailable,
                lastAcceptedAccuracyMeters,
                simulatedTrip,
                simulationFeedActive && simulatedTrip,
                stopConfirmationPending,
                pendingAlightCandidate,
                pendingAlightStopId,
                pendingAlightStopName
        );
        snapshot.requestedAtMillis = requestedAtMillis;
        attachAcceptedPosition(snapshot);
        lastSnapshot = snapshot;
        TrackingSessionStore.publish(snapshot);
    }

    private void attachAcceptedPosition(@NonNull TrackingSessionStore.LiveSnapshot snapshot) {
        Location location = lastAcceptedLocation;
        if (location == null) {
            return;
        }
        snapshot.currentLatitude = location.getLatitude();
        snapshot.currentLongitude = location.getLongitude();
        snapshot.currentLocationTimestampMillis = location.getTime();
    }

    private void publishFinalSnapshot(
            long movingSec,
            long dwellSec,
            long trafficSec,
            long unexpectedHaltSec,
            long slowCongestionSec,
            double avgSpeedKmh,
            double topSpeed,
            @NonNull TripState tripState,
            @NonNull JourneyStatus status,
            @Nullable String noticeMessage) {
        long delaySec = computeAccumulatedDelaySec(movingSec, dwellSec, trafficSec,
                unexpectedHaltSec);
        TrackingSessionStore.LiveSnapshot snapshot = new TrackingSessionStore.LiveSnapshot(
                routeId,
                false,
                false,
                tripState,
                0.0,
                currentStopIndex,
                delaySec,
                movingSec,
                dwellSec,
                trafficSec,
                0L,
                false,
                HaltReason.NONE,
                lastOffRoute,
                topSpeed,
                totalDistanceMeters / 1000.0,
                tripId,
                status,
                true,
                System.currentTimeMillis(),
                noticeMessage != null ? noticeMessage : "",
                originDepartureAnchorMillis(),
                currentDistanceAlongRouteKm,
                currentProgressFraction,
                totalDistanceMeters,
                Math.max(0.0, getRemainingDistanceMeters()),
                distanceToNextStopMeters,
                lastAcceptedBearingDegrees,
                currentStopId(),
                nextStopId(),
                trackingQuality,
                arrivalConfirmationPending,
                unexpectedHaltSec,
                slowCongestionSec,
                buildLiveStopSnapshots(),
                gpsAvailable,
                lastAcceptedAccuracyMeters,
                simulatedTrip,
                simulationFeedActive && simulatedTrip,
                false,
                false,
                null,
                null
        );
        snapshot.requestedAtMillis = requestedAtMillis;
        attachAcceptedPosition(snapshot);
        lastSnapshot = snapshot;
        TrackingSessionStore.publish(snapshot);
    }

    private long originDepartureAnchorMillis() {
        if (observedOriginDepartureMillis != null && observedOriginDepartureMillis > 0L) {
            return observedOriginDepartureMillis;
        }
        if (inferredOriginDepartureMillis != null && inferredOriginDepartureMillis > 0L) {
            return inferredOriginDepartureMillis;
        }
        return 0L;
    }

    private long computeAccumulatedDelaySec(
            long movingSec, long dwellSec, long trafficSec, long unexpectedHaltSec) {
        if (mapBaselineDurationSec <= 0L) {
            return Math.max(0L, dwellSec + trafficSec + unexpectedHaltSec);
        }
        long activeElapsedSec = movingSec + dwellSec + trafficSec + unexpectedHaltSec;
        double scaledBaselineSec = ServiceClassProfile.of(serviceClass)
                .computeRunningDurationSec(mapBaselineDurationSec);
        double expectedElapsedSec = scaledBaselineSec
                * Math.max(0.0, Math.min(1.0, lastProgressFraction));
        return Math.max(0L, Math.round(activeElapsedSec - expectedElapsedSec));
    }

    private double getRemainingDistanceMeters() {
        if (routeMatcher != null) {
            double total = routeMatcher.getTotalLengthMeters();
            double along = lastAcceptedAlongRouteMeters >= 0.0 ? lastAcceptedAlongRouteMeters : 0.0;
            return Math.max(0.0, total - along);
        }
        return 0.0;
    }

    @Nullable
    private String currentStopId() {
        if (currentStopIndex >= 0 && currentStopIndex < orderedStops.size()) {
            return orderedStops.get(currentStopIndex).stopId;
        }
        return null;
    }

    @Nullable
    private String nextStopId() {
        int next = currentStopIndex + 1;
        if (next >= 0 && next < orderedStops.size()) {
            return orderedStops.get(next).stopId;
        }
        return null;
    }

    @NonNull
    private List<TrackingSessionStore.LiveStopSnapshot> buildLiveStopSnapshots() {
        int count = Math.min(orderedStops.size(), orderedRouteStops.size());
        if (count <= 0) {
            return Collections.emptyList();
        }
        long nowMillis = System.currentTimeMillis();
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        LiveEtaProjection.Result projection = refreshLiveProjection(analysis, nowMillis);
        List<TrackingSessionStore.LiveStopSnapshot> snapshots = new ArrayList<>(count);
        if (projection.stops.size() == count) {
            for (int i = 0; i < count; i++) {
                StopEntity stop = orderedStops.get(i);
                LiveEtaProjection.StopProjection projected = projection.stops.get(i);
                // Baseline semantics on this snapshot: raw map-baseline reach/leave, while
                // the timeline's baseline column keeps the service-class expected baseline.
                long baselineReach = i < baselineReachMillis.length ? baselineReachMillis[i] : 0L;
                long baselineLeave = i < baselineLeaveMillis.length ? baselineLeaveMillis[i] : 0L;
                snapshots.add(new TrackingSessionStore.LiveStopSnapshot(
                        i,
                        stop.stopId,
                        projected.status,
                        baselineReach,
                        baselineLeave,
                        projected.liveReachMillis,
                        projected.liveLeaveMillis,
                        projected.hasObservedReach,
                        projected.hasObservedLeave,
                        projected.passageInferred,
                        projected.source,
                        projected.confidence));
            }
            return snapshots;
        }
        // Defensive fallback when corridor data is temporarily incomplete.
        for (int i = 0; i < count; i++) {
            StopEntity stop = orderedStops.get(i);
            StopProgressStatus status;
            if (i < currentStopIndex) {
                status = StopProgressStatus.PASSED;
            } else if (i == currentStopIndex) {
                status = StopProgressStatus.CURRENT;
            } else {
                status = StopProgressStatus.UPCOMING;
            }
            long baselineReach = i < baselineReachMillis.length ? baselineReachMillis[i] : 0L;
            long baselineLeave = i < baselineLeaveMillis.length ? baselineLeaveMillis[i] : 0L;
            long liveReach = i < predictedReachMillis.length ? predictedReachMillis[i] : 0L;
            long liveLeave = i < predictedLeaveMillis.length ? predictedLeaveMillis[i] : 0L;
            boolean observedReach = i < actualReachLoggedMillis.length
                    && actualReachLoggedMillis[i] > 0L;
            boolean observedLeave = i < actualLeaveLoggedMillis.length
                    && actualLeaveLoggedMillis[i] > 0L;
            boolean inferred = i < passageInferred.length && passageInferred[i];
            if (observedReach) {
                liveReach = actualReachLoggedMillis[i];
            }
            if (observedLeave) {
                liveLeave = actualLeaveLoggedMillis[i];
            }
            snapshots.add(new TrackingSessionStore.LiveStopSnapshot(
                    i, stop.stopId, status, baselineReach, baselineLeave,
                    liveReach, liveLeave,
                    observedReach && !inferred, observedLeave && !inferred, inferred,
                    EtaEstimateSource.SERVICE_CLASS_BASELINE,
                    LiveEtaProjection.BASELINE_CONFIDENCE));
        }
        return snapshots;
    }

    private void resetSessionState() {
        sessionGeneration++;
        stopLocationUpdates();
        stopSimulation();
        sessionInitialized = false;
        sessionActive = false;
        paused = false;
        finalizing = false;
        recoverySession = false;
        recoveryLoadPending = false;
        recoveryLiveStatus = null;
        resumeVerificationPending = false;
        resumeVerifier = null;
        resumeHasPersistedAnchor = false;
        lastAcceptedLocation = null;
        simulateGps = false;
        simulatedTrip = false;
        simulationFeedActive = false;
        gpsAvailable = true;
        lastAcceptedAccuracyMeters = Double.NaN;
        lastMatchedStopIndex = -1;
        lastMatchedStopDistanceMeters = Double.NaN;
        clearStopConfirmation();
        routeId = null;
        serviceClass = ServiceClass.ORD;
        operator = Operator.KSRTC;
        busId = null;
        tripId = -1L;
        requestedAtMillis = 0L;
        baselineReferenceMillis = 0L;
        mapBaselineDurationSec = 0L;
        routeTitle = "";
        journeyStatus = JourneyStatus.PENDING_LOCATION_VERIFICATION;
        statusBeforePause = null;
        routeOriginStopId = null;
        boardingStopId = null;
        boardingStandReachedMillis = null;
        actualBoardingMillis = null;
        observedOriginDepartureMillis = null;
        inferredOriginDepartureMillis = null;
        initialBaselineArrivalMillis = 0L;
        initialExpectedArrivalMillis = 0L;
        livePredictedArrivalMillis = 0L;
        predictionSource = EtaEstimateSource.UNAVAILABLE;
        predictionConfidence = 0.0;
        routePolyline = Collections.emptyList();
        boardingGeometry = null;
        departureEvidence.reset();
        departureConfirmMinMillis =
                AppPreferences.DEFAULT_DEPARTURE_CONFIRM_SEC * 1000L;
        boardingStopIndex = -1;
        sessionNoticeMessage = null;
        stopNodes = new ArrayList<>();
        stopNodeRouteIndices = new ArrayList<>();
        orderedStops = new ArrayList<>();
        orderedRouteStops = new ArrayList<>();
        expectedDwellSec = new int[0];
        baselineReachMillis = new long[0];
        baselineLeaveMillis = new long[0];
        predictedReachMillis = new long[0];
        predictedLeaveMillis = new long[0];
        stableSpeedEstimator.clear();
        historicalSamples = Collections.emptyList();
        telemetrySampler.reset();
        lastProgressPersistElapsedMillis = 0L;
        analyzer = null;
        routeMatcher = null;
        gpsFixFilter = null;
        trackingQuality = TrackingQuality.OK;
        consecutiveRejectedFixes = 0;
        lastAcceptedBearingDegrees = Double.NaN;
        currentDistanceAlongRouteKm = 0.0;
        currentProgressFraction = 0.0;
        distanceToNextStopMeters = Double.NaN;
        lastAcceptedAlongRouteMeters = -1.0;
        arrivalConfirmationPending = false;
        actualReachLoggedMillis = new long[0];
        actualLeaveLoggedMillis = new long[0];
        passageInferred = new boolean[0];
        lastLeaveUnexpectedSec = 0L;
        lastLeaveStopMillis = 0L;
        previousLocation = null;
        lastReportedSpeedKmh = 0.0;
        topSpeedKmh = 0.0;
        totalDistanceMeters = 0.0;
        lastProgressFraction = 0.0;
        lastOffRoute = false;
        insideStopIndex = -1;
        lastReachedStopIndex = -1;
        currentStopIndex = -1;
        lastLeaveMovingSec = 0L;
        lastLeaveTrafficSec = 0L;
        lastObservedHaltAtStop = HaltReason.NONE;
        activeStopLog = null;
        lastSnapshot = null;
        lastTickElapsedMillis = 0L;
        lastNotificationElapsedMillis = 0L;
    }

    // ---------------------------------------------------------------------
    // Notification
    // ---------------------------------------------------------------------

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_tracking_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notification_channel_tracking_desc));
        channel.setShowBadge(false);
        channel.enableVibration(false);
        channel.setSound(null, null);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        manager.createNotificationChannel(channel);
    }

    @NonNull
    private Notification buildNotification(@Nullable TrackingSessionStore.LiveSnapshot snapshot) {
        TripState state = snapshot != null ? snapshot.tripState : TripState.WAITING;
        boolean isPausedNow = snapshot != null ? snapshot.isPaused : paused;
        JourneyStatus statusNow = snapshot != null ? snapshot.journeyStatus : journeyStatus;
        String stateLabel = isPausedNow
                ? getString(R.string.notification_tracking_paused)
                : journeyStatusLabel(statusNow, state);
        boolean simulatedNow = snapshot != null ? snapshot.simulated : simulatedTrip;
        boolean simulationFeedActiveNow = snapshot != null
                ? snapshot.simulationFeedActive
                : (simulatedTrip && simulationFeedActive);
        TrackingQuality trackingQualityNow = snapshot != null
                ? snapshot.trackingQuality : trackingQuality;
        boolean gpsUnavailableNow = !simulatedNow
                && (snapshot != null
                ? (!snapshot.gpsAvailable || trackingQualityNow == TrackingQuality.GPS_UNAVAILABLE)
                : (!gpsAvailable || trackingQualityNow == TrackingQuality.GPS_UNAVAILABLE));
        boolean activeNow = snapshot != null
                ? snapshot.isTracking
                : (statusNow == JourneyStatus.ACTIVE || statusNow == JourneyStatus.PAUSED);
        double speed = snapshot != null ? snapshot.speedKmh : 0.0;
        long delaySec = snapshot != null ? snapshot.accumulatedDelaySec : 0L;
        double distanceMeters = snapshot != null
                ? snapshot.distanceToNextStopMeters : Double.NaN;
        double remainingMeters = snapshot != null
                ? snapshot.remainingDistanceMeters : Double.NaN;

        String currentStopName = stopNameAt(currentStopIndex);
        String nextStopName = stopNameAt(currentStopIndex + 1);

        TrackingNotificationModel.Input input = new TrackingNotificationModel.Input();
        input.routeTitle = routeTitle != null ? routeTitle : "";
        input.stateLabel = stateLabel;
        input.currentStopName = currentStopName;
        input.nextStopName = nextStopName;
        input.paused = isPausedNow;
        input.gpsUnavailable = gpsUnavailableNow;
        input.simulated = simulatedNow;
        input.simulationFeedActive = simulationFeedActiveNow;
        input.activeTracking = activeNow;
        input.detailedNotification = prefs.isDetailedTrackingNotificationEnabled();
        input.distanceToNextStopMeters = distanceMeters;
        input.remainingDistanceMeters = remainingMeters;
        input.speedKmh = speed;
        input.predictedArrivalMillis = livePredictedArrivalMillis;
        input.predictionSource = predictionSource;
        input.predictionConfidence = predictionConfidence;
        input.accumulatedDelaySec = delaySec;
        TrackingNotificationModel model = TrackingNotificationModel.from(input);

        String baseTitle = !model.routeTitle.isEmpty()
                ? model.routeTitle
                : getString(R.string.notification_tracking_title);
        String title = baseTitle;

        String stateLine;
        if (model.paused) {
            stateLine = !model.nextStopName.isEmpty()
                    ? getString(R.string.notification_tracking_paused_with_next_fmt,
                            model.nextStopName)
                    : getString(R.string.notification_tracking_paused);
        } else if (model.gpsUnavailable) {
            stateLine = getString(R.string.notification_tracking_state_gps_waiting);
        } else if (!model.nextStopName.isEmpty()) {
            stateLine = getString(
                    R.string.notification_tracking_content_next_fmt,
                    model.stateLabel,
                    model.nextStopName);
        } else {
            stateLine = model.stateLabel;
        }

        String content;
        if (stopConfirmationPending) {
            content = pendingAlightCandidate && pendingAlightStopName != null
                    ? getString(R.string.notification_tracking_confirm_alight_fmt,
                            pendingAlightStopName)
                    : getString(R.string.notification_tracking_confirm_stop);
        } else {
            content = stateLine;
        }

        StringBuilder detail = new StringBuilder();
        detail.append(stateLine);
        if (model.showSpeed) {
            detail.append('\n').append(getString(
                    R.string.notification_tracking_line_speed_fmt,
                    Math.round(model.speedKmh)));
        }
        if (model.simulationFeedActive) {
            detail.append('\n').append(getString(R.string.notification_tracking_line_simulated));
        } else if (model.simulated) {
            detail.append('\n').append(getString(R.string.notification_tracking_line_synthetic));
        }
        if (model.paused) {
            detail.append('\n').append(getString(R.string.notification_tracking_line_paused));
        } else if (model.gpsUnavailable) {
            detail.append('\n').append(getString(R.string.notification_tracking_line_gps_unavailable));
        }
        if (model.detailed) {
            if (!model.currentStopName.isEmpty()) {
                detail.append('\n').append(getString(
                        R.string.notification_tracking_line_current_fmt, model.currentStopName));
            }
            if (model.showEta) {
                String arrivalText = DateTimeFormatter.ofPattern("hh:mm a", Locale.US)
                        .format(Instant.ofEpochMilli(model.predictedArrivalMillis)
                                .atZone(ZoneId.systemDefault()))
                        .toLowerCase(Locale.US);
                if (model.showRemainingDistance) {
                    detail.append('\n').append(getString(
                            R.string.notification_tracking_line_eta_remaining_fmt,
                            arrivalText,
                            formatRemainingNotificationDistance(
                                    model.remainingDistanceMeters)));
                } else {
                    detail.append('\n').append(getString(
                            R.string.notification_tracking_line_eta_short_fmt, arrivalText));
                }
                if (model.delayMinutes > 0) {
                    detail.append('\n').append(getString(
                            R.string.notification_tracking_line_delay_fmt,
                            model.delayMinutes));
                }
            } else if (model.showDistance) {
                detail.append('\n').append(getString(
                        R.string.notification_tracking_line_next_distance_fmt,
                        formatNotificationDistance(model.distanceToNextStopMeters)));
            }
        }

        Intent openIntent = new Intent(this, TimelineActivity.class);
        if (routeId != null) {
            openIntent.putExtra(TimelineActivity.EXTRA_ROUTE_ID, routeId);
        }
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPendingIntent = PendingIntent.getActivity(
                this, REQ_CONTENT, openIntent, pendingIntentFlags());

        boolean showResumeAction = isPausedNow;
        Intent toggleIntent = buildPauseResumeIntent(this, !showResumeAction);
        PendingIntent togglePendingIntent = PendingIntent.getService(
                this,
                showResumeAction ? REQ_RESUME : REQ_PAUSE,
                toggleIntent,
                pendingIntentFlags());
        NotificationCompat.Action toggleAction = new NotificationCompat.Action(
                showResumeAction ? R.drawable.ic_notif_play : R.drawable.ic_notif_pause,
                showResumeAction
                        ? getString(R.string.notification_tracking_action_resume)
                        : getString(R.string.notification_tracking_action_pause),
                togglePendingIntent);

        Intent stopIntent = buildStopIntent(this);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, REQ_STOP, stopIntent, pendingIntentFlags());
        NotificationCompat.Action stopAction = new NotificationCompat.Action(
                R.drawable.ic_notif_stop,
                getString(R.string.notification_tracking_action_stop),
                stopPendingIntent);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_tracking)
                .setContentTitle(title)
                .setContentText(content)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(detail.toString()))
                .setContentIntent(contentPendingIntent);
        if (model.simulated) {
            builder.setSubText(getString(R.string.notification_tracking_simulated_badge));
        }
        builder.setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW);
        if (statusNow == JourneyStatus.ACTIVE || statusNow == JourneyStatus.PAUSED) {
            builder.addAction(toggleAction);
        }
        builder.addAction(stopAction);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    @NonNull
    private String stopNameAt(int index) {
        if (index < 0 || index >= orderedStops.size()) {
            return "";
        }
        StopEntity stop = orderedStops.get(index);
        if (stop == null || stop.stopName == null) {
            return "";
        }
        return stop.stopName.trim();
    }

    @NonNull
    private String formatNotificationDistance(double meters) {
        if (meters >= 1000.0) {
            return getString(R.string.notification_tracking_distance_km_fmt, meters / 1000.0);
        }
        return getString(R.string.notification_tracking_distance_meters_fmt,
                Math.max(0.0, meters));
    }

    @NonNull
    private String formatRemainingNotificationDistance(double meters) {
        if (meters >= 1000.0) {
            return getString(R.string.notification_tracking_remaining_km_fmt, meters / 1000.0);
        }
        return getString(R.string.notification_tracking_remaining_meters_fmt,
                Math.max(0.0, meters));
    }

    private String journeyStatusLabel(@Nullable JourneyStatus status, @Nullable TripState state) {
        if (status == null) {
            return stateLabel(state);
        }
        switch (status) {
            case PENDING_LOCATION_VERIFICATION:
                return getString(R.string.notification_tracking_state_verifying);
            case WAITING_AT_ORIGIN:
                return getString(R.string.notification_tracking_state_waiting_origin);
            case WAITING_FOR_DEPARTURE:
                return getString(R.string.notification_tracking_state_waiting_departure);
            case PAUSED:
                return getString(R.string.notification_tracking_paused);
            case COMPLETED:
                return getString(R.string.notification_tracking_state_arrived);
            case CANCELLED:
                return getString(R.string.notification_tracking_state_cancelled);
            case INTERRUPTED:
                return getString(R.string.notification_tracking_state_interrupted);
            case ACTIVE:
            default:
                return stateLabel(state);
        }
    }

    private String stateLabel(@Nullable TripState state) {
        if (state == null) {
            return getString(R.string.notification_tracking_state_waiting_departure);
        }
        switch (state) {
            case WAITING:
                return getString(R.string.notification_tracking_state_waiting_departure);
            case APPROACHING_STOP:
                return getString(R.string.notification_tracking_state_approaching_stop);
            case BOARDING_DWELL:
                return getString(R.string.notification_tracking_state_boarding);
            case CREEPING_CONGESTION:
                return getString(R.string.notification_tracking_state_creeping);
            case UNEXPECTED_HALT:
                return getString(R.string.notification_tracking_state_unexpected_halt);
            case TRAFFIC_BLOCK:
                return getString(R.string.notification_tracking_state_traffic);
            case ARRIVAL_PENDING:
                return getString(R.string.notification_tracking_state_arrival_pending);
            case ARRIVED:
                return getString(R.string.notification_tracking_state_arrived);
            case MOVING:
            default:
                return getString(R.string.notification_tracking_state_moving);
        }
    }

    private static int pendingIntentFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    }

    private void maybeUpdateNotification() {
        if (!sessionInitialized || destroyed) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (nowElapsed - lastNotificationElapsedMillis < NOTIFICATION_THROTTLE_MS) {
            return;
        }
        updateNotification(false);
    }

    private void updateNotification(boolean force) {
        if (!sessionInitialized || destroyed) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (!force && nowElapsed - lastNotificationElapsedMillis < NOTIFICATION_THROTTLE_MS) {
            return;
        }
        lastNotificationElapsedMillis = nowElapsed;
        try {
            startForegroundCompat(buildNotification(lastSnapshot));
        } catch (SecurityException ignored) {
            // Foreground promotion was already granted; ignore transient update failures.
        }
    }

    private void startForegroundCompat(@NonNull Notification notification) {
        int serviceType;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (simulateGps) {
                // The synthetic feed never touches device location, so it must not claim the
                // location foreground-service type or require location permission.
                serviceType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                        ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                        : 0;
            } else {
                serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            }
        } else {
            serviceType = 0;
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType);
    }

    // ---------------------------------------------------------------------
    // Location availability & permission helpers
    // ---------------------------------------------------------------------

    /**
     * Handles Android's location availability signal. An unavailable provider marks the session
     * GPS-unavailable and shows an honest notice; it never advances progress or timers.
     */
    private void handleLocationAvailability(boolean available) {
        if (simulateGps || !sessionInitialized || finalizing || destroyed) {
            return;
        }
        if (gpsAvailable == available) {
            return;
        }
        gpsAvailable = available;
        if (!available) {
            if (journeyStatus == JourneyStatus.ACTIVE || journeyStatus == JourneyStatus.PAUSED) {
                trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
            }
            stableSpeedEstimator.clear();
            lastReportedSpeedKmh = 0.0;
            sessionNoticeMessage = getString(R.string.timeline_notice_gps_unavailable);
        } else if (sessionNoticeMessage != null
                && sessionNoticeMessage.equals(getString(R.string.timeline_notice_gps_unavailable))) {
            sessionNoticeMessage = null;
        }
        publishSnapshot(false);
        updateNotification(true);
    }

    /**
     * Live tracking requires precise foreground location. If the permission is revoked while a
     * session is active, the session is cancelled safely with an honest notice instead of
     * crashing or pretending to keep tracking.
     */
    private boolean ensureLocationPermissionForTracking() {
        if (simulateGps || hasLocationPermission()) {
            return true;
        }
        if (sessionInitialized && !finalizing) {
            sessionNoticeMessage = getString(R.string.timeline_notice_location_permission_revoked);
            if (recoverySession) {
                abortResumeRecovery(getString(R.string.recovery_resume_permission_required));
            } else {
                finalizeSession(SessionEnd.CANCELLED, true);
            }
        }
        return false;
    }

    private boolean hasLocationPermission() {
        return hasFineLocationPermission();
    }

    private boolean hasFineLocationPermission() {
        return ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
}
