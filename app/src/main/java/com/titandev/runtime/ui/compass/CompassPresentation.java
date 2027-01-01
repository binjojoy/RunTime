package com.titandev.runtime.ui.compass;

import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.StopCoordinatePolicy;

import java.util.Locale;

/**
 * Pure-Java Compass/Direction presentation and availability rules.
 *
 * <p>The dial is fixed to map north. The pointer is the geometric bearing from the accepted
 * current GPS position to the mapped next stop, never the device orientation and never the GPS
 * course/vehicle travel heading (which is kept separate as {@code gpsCourseDegrees}). A value is
 * shown only when the active session, fix freshness, accuracy, coordinate validity and next-stop
 * coordinates are all usable.</p>
 */
public final class CompassPresentation {

    /** Fixes older than this relative to the snapshot are treated as stale. */
    public static final long MAX_FIX_AGE_MILLIS = 15_000L;
    /** Highest accepted GPS accuracy for drawing a bearing. */
    public static final double MAX_TRUSTED_ACCURACY_METERS = 100.0;
    /** Speeds below this are shown as stationary. */
    public static final double STATIONARY_SPEED_KMH = 1.0;

    public enum State {
        NO_SESSION,
        FINAL_STOP,
        WAITING,
        WEAK_GPS,
        NO_STOP_COORDS,
        PAUSED,
        STATIONARY,
        LIVE
    }

    public enum NoticeKind {
        NONE,
        SIMULATED,
        WEAK_GPS,
        PAUSED,
        NO_SESSION,
        APPROXIMATE_STOP,
        CONFLICT_STOP
    }

    public static final class Input {
        public boolean hasSession;
        public boolean isTracking;
        public boolean isPaused;
        public boolean completed;
        public boolean atFinalStop;
        /** Session exists but is still verifying/waiting for a fresh fix. */
        public boolean isVerifying;
        public boolean gpsAvailable = true;
        /** False when tracking quality reports stale/unusable fixes despite a provider flag. */
        public boolean trackingQualityOk = true;
        public boolean simulated;
        public double speedKmh = Double.NaN;
        public double gpsAccuracyMeters = Double.NaN;
        public double distanceToNextStopMeters = Double.NaN;
        /** GPS course / vehicle travel heading from the snapshot; never used as target bearing. */
        public double gpsCourseDegrees = Double.NaN;
        public double currentLatitude = Double.NaN;
        public double currentLongitude = Double.NaN;
        public long currentLocationTimestampMillis;
        public long snapshotTimestampMillis;
        public String nextStopName = "";
        public boolean nextStopHasCoordinates;
        @androidx.annotation.Nullable
        public String nextStopCoordinateStatus;
        public double nextStopLatitude = Double.NaN;
        public double nextStopLongitude = Double.NaN;
        public String finalStopName = "";
        /** e.g. "KSRTC FP · A7501" from the active session; may be empty. */
        public String sessionLabel = "";
    }

    public final State state;
    public final String subtitle;
    public final String roleLabel;
    public final String headingText;
    public final boolean headingMuted;
    public final String targetText;
    public final boolean showNeedle;
    public final double needleBearingDegrees;
    public final boolean bearingIsGeometric;
    public final boolean showMetrics;
    public final String distanceText;
    public final boolean distancePrimary;
    public final String speedText;
    public final String accuracyText;
    public final NoticeKind noticeKind;
    public final String noticeText;
    public final boolean simulated;
    public final boolean hasReliableFix;

    private CompassPresentation(
            State state,
            String subtitle,
            String roleLabel,
            String headingText,
            boolean headingMuted,
            String targetText,
            boolean showNeedle,
            double needleBearingDegrees,
            boolean bearingIsGeometric,
            boolean showMetrics,
            String distanceText,
            boolean distancePrimary,
            String speedText,
            String accuracyText,
            NoticeKind noticeKind,
            String noticeText,
            boolean simulated,
            boolean hasReliableFix) {
        this.state = state;
        this.subtitle = subtitle;
        this.roleLabel = roleLabel;
        this.headingText = headingText;
        this.headingMuted = headingMuted;
        this.targetText = targetText;
        this.showNeedle = showNeedle;
        this.needleBearingDegrees = needleBearingDegrees;
        this.bearingIsGeometric = bearingIsGeometric;
        this.showMetrics = showMetrics;
        this.distanceText = distanceText;
        this.distancePrimary = distancePrimary;
        this.speedText = speedText;
        this.accuracyText = accuracyText;
        this.noticeKind = noticeKind;
        this.noticeText = noticeText;
        this.simulated = simulated;
        this.hasReliableFix = hasReliableFix;
    }

    public static ResultBuilder builder() {
        return new ResultBuilder();
    }

    /** Small internal builder keeps evaluate() readable without a huge constructor call. */
    public static final class ResultBuilder {
        private State state = State.NO_SESSION;
        private String subtitle = "";
        private String roleLabel = "";
        private String headingText = "";
        private boolean headingMuted;
        private String targetText = "";
        private boolean showNeedle;
        private double needleBearingDegrees = Double.NaN;
        private boolean bearingIsGeometric;
        private boolean showMetrics = true;
        private String distanceText = "--";
        private boolean distancePrimary;
        private String speedText = "--";
        private String accuracyText = "Unavailable";
        private NoticeKind noticeKind = NoticeKind.NONE;
        private String noticeText = "";
        private boolean simulated;
        private boolean hasReliableFix;

        ResultBuilder state(State v) { state = v; return this; }
        ResultBuilder subtitle(String v) { subtitle = v != null ? v : ""; return this; }
        ResultBuilder roleLabel(String v) { roleLabel = v != null ? v : ""; return this; }
        ResultBuilder heading(String v, boolean muted) {
            headingText = v != null ? v : "";
            headingMuted = muted;
            return this;
        }
        ResultBuilder target(String v) { targetText = v != null ? v : ""; return this; }
        ResultBuilder needle(boolean show, double degrees, boolean geometric) {
            showNeedle = show;
            needleBearingDegrees = degrees;
            bearingIsGeometric = geometric;
            return this;
        }
        ResultBuilder metrics(boolean show) { showMetrics = show; return this; }
        ResultBuilder distance(String text, boolean primary) {
            distanceText = text != null ? text : "--";
            distancePrimary = primary;
            return this;
        }
        ResultBuilder speed(String text) { speedText = text != null ? text : "--"; return this; }
        ResultBuilder accuracy(String text) {
            accuracyText = text != null ? text : "Unavailable";
            return this;
        }
        ResultBuilder notice(NoticeKind kind, String text) {
            noticeKind = kind != null ? kind : NoticeKind.NONE;
            noticeText = text != null ? text : "";
            return this;
        }
        ResultBuilder simulated(boolean v) { simulated = v; return this; }
        ResultBuilder reliableFix(boolean v) { hasReliableFix = v; return this; }

        public CompassPresentation build() {
            return new CompassPresentation(
                    state, subtitle, roleLabel, headingText, headingMuted, targetText,
                    showNeedle, needleBearingDegrees, bearingIsGeometric, showMetrics,
                    distanceText, distancePrimary, speedText, accuracyText,
                    noticeKind, noticeText, simulated, hasReliableFix);
        }
    }

    public static CompassPresentation evaluate(Input input) {
        Input in = input != null ? input : new Input();
        String meta = trim(in.sessionLabel);
        boolean simulated = in.simulated;

        if (!in.hasSession) {
            CompassPresentation r = builder()
                    .state(State.NO_SESSION)
                    .subtitle("No active live trip")
                    .roleLabel("Compass inactive")
                    .heading("No active session", true)
                    .target("Direction & compass is available during a live trip")
                    .metrics(false)
                    .notice(NoticeKind.NO_SESSION,
                            "Start a live trip from a route to view bearing to the next stop")
                    .build();
            return r;
        }

        if (in.completed || in.atFinalStop) {
            String finalName = trim(in.finalStopName);
            String target = finalName.isEmpty()
                    ? "At final stop" : "At final stop \u00b7 " + finalName;
            String subtitle = meta.isEmpty() ? "Route complete"
                    : meta + " \u00b7 Route complete";
            CompassPresentation r = builder()
                    .state(State.FINAL_STOP)
                    .subtitle(subtitle)
                    .roleLabel("Journey complete")
                    .heading("Arrived", false)
                    .target(target)
                    .needle(false, Double.NaN, false)
                    .metrics(true)
                    .distance("0.0 km", true)
                    .speed("0 km/h")
                    .accuracy(formatAccuracy(in.gpsAccuracyMeters, simulated))
                    .simulated(simulated)
                    .reliableFix(isFixReliable(in))
                    .build();
            if (simulated) {
                r = withNotice(r, NoticeKind.SIMULATED,
                        "Simulated trip active \u00b7 Compass values are simulated");
            }
            return r;
        }

        boolean reliableFix = isFixReliable(in);
        String nextName = trim(in.nextStopName);
        String accuracyText = formatAccuracy(in.gpsAccuracyMeters, simulated);
        String speedText = formatSpeed(in.speedKmh);

        if (in.isPaused) {
            String subtitle = meta.isEmpty() ? "Paused" : meta + " \u00b7 Paused";
            return builder()
                    .state(State.PAUSED)
                    .subtitle(subtitle)
                    .roleLabel("Bearing to next stop")
                    .heading("Tracking paused", true)
                    .target("Resume tracking to refresh direction")
                    .needle(false, Double.NaN, false)
                    .metrics(true)
                    .distance("--", false)
                    .speed("--")
                    .accuracy(simulated ? "Simulated" : "Unavailable")
                    .notice(NoticeKind.PAUSED,
                            "Tracking paused \u00b7 Bearing refreshes when tracking resumes")
                    .simulated(simulated)
                    .reliableFix(false)
                    .build();
        }

        // A session that exists but has not started live tracking yet (for example while waiting
        // for departure or verifying the starting position) cannot show a live bearing.
        if (!in.isTracking) {
            String reason = in.isVerifying ? "Verifying location" : "Waiting for trip to start";
            String subtitle = meta.isEmpty() ? reason : meta + " \u00b7 " + reason;
            String target = in.isVerifying
                    ? "Confirming your position along the route"
                    : "Direction becomes available when tracking starts";
            return builder()
                    .state(State.WAITING)
                    .subtitle(subtitle)
                    .roleLabel("Bearing to next stop")
                    .heading("Direction unavailable", true)
                    .target(target)
                    .needle(false, Double.NaN, false)
                    .metrics(true)
                    .distance("--", false)
                    .speed("--")
                    .accuracy(accuracyText)
                    .simulated(simulated)
                    .reliableFix(false)
                    .build();
        }

        if (!reliableFix) {
            String subtitle = meta.isEmpty() ? "Weak GPS" : meta + " \u00b7 Weak GPS";
            return builder()
                    .state(State.WEAK_GPS)
                    .subtitle(subtitle)
                    .roleLabel("Bearing to next stop")
                    .heading("Direction unavailable", true)
                    .target("Waiting for a reliable GPS fix")
                    .needle(false, Double.NaN, false)
                    .metrics(true)
                    .distance("--", false)
                    .speed("--")
                    .accuracy(accuracyText)
                    .notice(NoticeKind.WEAK_GPS,
                            "No reliable current GPS fix \u00b7 Compass paused")
                    .simulated(simulated)
                    .reliableFix(false)
                    .build();
        }

        if (StopCoordinatePolicy.isConflictStatus(in.nextStopCoordinateStatus)) {
            String subtitle;
            if (simulated) {
                subtitle = meta.isEmpty() ? "Simulated trip" : meta + " \u00b7 Simulated trip";
            } else {
                subtitle = meta.isEmpty() ? "Live snapshot" : meta + " \u00b7 Live snapshot";
            }
            String target = nextName.isEmpty()
                    ? "Next-stop pin needs confirmation"
                    : "Next-stop pin for " + nextName + " needs confirmation";
            return builder()
                    .state(State.NO_STOP_COORDS)
                    .subtitle(subtitle)
                    .roleLabel("Bearing to next stop")
                    .heading("Direction unavailable", true)
                    .target(target)
                    .needle(false, Double.NaN, false)
                    .metrics(true)
                    .distance("--", false)
                    .speed(speedText)
                    .accuracy(accuracyText)
                    .notice(NoticeKind.CONFLICT_STOP,
                            simulated
                                    ? "Simulated trip active \u00b7 Next-stop pin needs "
                                    + "confirmation before direction is shown"
                                    : "Next-stop pin conflicts with the route \u00b7 Confirm or "
                                    + "edit the stop pin before direction is shown")
                    .simulated(simulated)
                    .reliableFix(true)
                    .build();
        }

        if (nextStopHasUsableLocation(in) && nextStopIsApproximate(in)) {
            String subtitle;
            if (simulated) {
                subtitle = meta.isEmpty() ? "Simulated trip" : meta + " \u00b7 Simulated trip";
            } else {
                subtitle = meta.isEmpty() ? "Live snapshot" : meta + " \u00b7 Live snapshot";
            }
            String target = nextName.isEmpty()
                    ? "Next-stop pin is approximate"
                    : "Next-stop pin for " + nextName + " is approximate";
            String noticeText = simulated
                    ? "Simulated trip active \u00b7 Next-stop location is approximate \u00b7 "
                    + "Confirm the stop pin for direction"
                    : "Next-stop location is approximate \u00b7 Confirm the stop pin "
                    + "for direction";
            return builder()
                    .state(State.NO_STOP_COORDS)
                    .subtitle(subtitle)
                    .roleLabel("Bearing to next stop")
                    .heading("Direction unavailable", true)
                    .target(target)
                    .needle(false, Double.NaN, false)
                    .metrics(true)
                    .distance("--", false)
                    .speed(speedText)
                    .accuracy(accuracyText)
                    .notice(NoticeKind.APPROXIMATE_STOP, noticeText)
                    .simulated(simulated)
                    .reliableFix(true)
                    .build();
        }

        double geom = geometricBearing(in, true);
        if (!nextStopHasUsableLocation(in) || !Double.isFinite(geom)) {
            String subtitle;
            if (simulated) {
                subtitle = meta.isEmpty() ? "Simulated trip" : meta + " \u00b7 Simulated trip";
            } else {
                subtitle = meta.isEmpty() ? "Live snapshot" : meta + " \u00b7 Live snapshot";
            }
            String target = nextName.isEmpty()
                    ? "Next-stop location is unavailable"
                    : "Next-stop location for " + nextName + " is unavailable";
            CompassPresentation r = builder()
                    .state(State.NO_STOP_COORDS)
                    .subtitle(subtitle)
                    .roleLabel("Bearing to next stop")
                    .heading("Direction unavailable", true)
                    .target(target)
                    .needle(false, Double.NaN, false)
                    .metrics(true)
                    .distance("--", false)
                    .speed(speedText)
                    .accuracy(accuracyText)
                    .simulated(simulated)
                    .reliableFix(true)
                    .build();
            if (simulated) {
                r = withNotice(r, NoticeKind.SIMULATED,
                        "Simulated trip active \u00b7 Compass values are simulated");
            }
            return r;
        }

        boolean stationary = Double.isFinite(in.speedKmh)
                && in.speedKmh < STATIONARY_SPEED_KMH;
        State state = stationary ? State.STATIONARY : State.LIVE;
        String subtitle;
        if (simulated) {
            subtitle = meta.isEmpty() ? "Simulated trip" : meta + " \u00b7 Simulated trip";
        } else if (stationary) {
            subtitle = meta.isEmpty() ? "Stationary" : meta + " \u00b7 Stationary";
        } else {
            subtitle = meta.isEmpty() ? "Live snapshot" : meta + " \u00b7 Live snapshot";
        }
        String roleLabel = simulated ? "Simulated bearing to next stop" : "Bearing to next stop";
        String target = nextName;
        if (stationary) {
            target = nextName.isEmpty()
                    ? "Bus stopped (travel heading unavailable)"
                    : nextName + " \u00b7 Bus stopped (travel heading unavailable)";
        }
        boolean distanceValid = Double.isFinite(in.distanceToNextStopMeters)
                && in.distanceToNextStopMeters >= 0.0;
        CompassPresentation r = builder()
                .state(state)
                .subtitle(subtitle)
                .roleLabel(roleLabel)
                .heading(formatHeading(geom), false)
                .target(target)
                .needle(true, geom, true)
                .metrics(true)
                .distance(distanceValid ? formatDistance(in.distanceToNextStopMeters) : "--",
                        distanceValid)
                .speed(speedText)
                .accuracy(accuracyText)
                .simulated(simulated)
                .reliableFix(true)
                .build();
        if (simulated) {
            r = withNotice(r, NoticeKind.SIMULATED,
                    "Simulated trip active \u00b7 Compass values are simulated");
        }
        return r;
    }

    private static CompassPresentation withNotice(
            CompassPresentation r, NoticeKind kind, String text) {
        return builder()
                .state(r.state).subtitle(r.subtitle).roleLabel(r.roleLabel)
                .heading(r.headingText, r.headingMuted)
                .target(r.targetText)
                .needle(r.showNeedle, r.needleBearingDegrees, r.bearingIsGeometric)
                .metrics(r.showMetrics)
                .distance(r.distanceText, r.distancePrimary)
                .speed(r.speedText).accuracy(r.accuracyText)
                .notice(kind, text)
                .simulated(r.simulated).reliableFix(r.hasReliableFix)
                .build();
    }

    /** True only when GPS availability, quality, coordinates, accuracy and freshness all pass. */
    public static boolean isFixReliable(Input in) {
        if (in == null || !in.gpsAvailable || !in.trackingQualityOk) {
            return false;
        }
        if (!GeoMath.isValidCoordinate(in.currentLatitude, in.currentLongitude)) {
            return false;
        }
        if (!Double.isFinite(in.gpsAccuracyMeters) || in.gpsAccuracyMeters < 0.0
                || in.gpsAccuracyMeters > MAX_TRUSTED_ACCURACY_METERS) {
            return false;
        }
        if (in.currentLocationTimestampMillis <= 0L || in.snapshotTimestampMillis <= 0L) {
            return false;
        }
        long age = in.snapshotTimestampMillis - in.currentLocationTimestampMillis;
        if (age < -5_000L || age > MAX_FIX_AGE_MILLIS) {
            return false;
        }
        return true;
    }

    private static boolean nextStopHasUsableLocation(Input in) {
        return in.nextStopHasCoordinates
                && StopCoordinatePolicy.isGpsMatchTarget(
                true, in.nextStopLatitude, in.nextStopLongitude,
                in.nextStopCoordinateStatus);
    }

    private static boolean nextStopIsApproximate(Input in) {
        return StopCoordinatePolicy.classify(
                true, in.nextStopLatitude, in.nextStopLongitude,
                in.nextStopCoordinateStatus) == StopCoordinatePolicy.Quality.APPROXIMATE;
    }

    private static double geometricBearing(Input in, boolean fixUsable) {
        if (!fixUsable || !nextStopHasUsableLocation(in)) {
            return Double.NaN;
        }
        return GeoMath.initialBearingDegrees(
                in.currentLatitude, in.currentLongitude,
                in.nextStopLatitude, in.nextStopLongitude);
    }

    /** Formats an integer degree and 8-wind cardinal label, e.g. "94° E". */
    public static String formatHeading(double bearingDegrees) {
        if (!Double.isFinite(bearingDegrees)) {
            return "Direction unavailable";
        }
        double normalized = ((bearingDegrees % 360.0) + 360.0) % 360.0;
        int rounded = (int) Math.round(normalized);
        if (rounded >= 360) {
            rounded = 0;
        }
        String[] cardinals = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int index = (int) Math.round(normalized / 45.0) % 8;
        return String.format(Locale.US, "%d\u00b0 %s", rounded, cardinals[index]);
    }

    public static String formatDistance(double meters) {
        if (!Double.isFinite(meters) || meters < 0.0) {
            return "--";
        }
        if (meters >= 1000.0) {
            return String.format(Locale.US, "%.1f km", meters / 1000.0);
        }
        return String.format(Locale.US, "%d m", Math.round(meters));
    }

    public static String formatSpeed(double speedKmh) {
        if (!Double.isFinite(speedKmh) || speedKmh < 0.0) {
            return "--";
        }
        return String.format(Locale.US, "%d km/h", Math.round(speedKmh));
    }

    public static String formatAccuracy(double accuracyMeters, boolean simulated) {
        if (simulated) {
            return "Simulated";
        }
        if (!Double.isFinite(accuracyMeters) || accuracyMeters < 0.0) {
            return "Unavailable";
        }
        return String.format(Locale.US, "\u00b1%d m", Math.round(accuracyMeters));
    }

    private static String trim(String value) {
        return value != null ? value.trim() : "";
    }
}
