package com.titandev.runtime.domain;

/**
 * Pure-Java content selection for the ongoing live-tracking notification.
 *
 * <p>The notification intentionally carries route, journey state, current/next stop, distance to
 * the next stop and a predicted arrival/delay only when a reliable prediction exists. It never
 * shows moving/dwell/traffic stopwatch timers.</p>
 */
public final class TrackingNotificationModel {

    public static final double MIN_RELIABLE_CONFIDENCE = 0.5;

    public static final class Input {
        public String routeTitle = "";
        public String stateLabel = "";
        public String currentStopName = "";
        public String nextStopName = "";
        public boolean paused;
        public boolean gpsUnavailable;
        public boolean simulated;
        public boolean simulationFeedActive;
        public boolean activeTracking;
        public boolean detailedNotification = true;
        public double distanceToNextStopMeters = Double.NaN;
        public double remainingDistanceMeters = Double.NaN;
        public double speedKmh = Double.NaN;
        public long predictedArrivalMillis;
        public EtaEstimateSource predictionSource = EtaEstimateSource.UNAVAILABLE;
        public double predictionConfidence;
        public long accumulatedDelaySec;
    }

    public final String routeTitle;
    public final String stateLabel;
    public final String currentStopName;
    public final String nextStopName;
    public final boolean paused;
    public final boolean gpsUnavailable;
    public final boolean simulated;
    public final boolean simulationFeedActive;
    public final boolean detailed;
    public final boolean activeTracking;
    public final boolean showDistance;
    public final boolean showSpeed;
    public final double speedKmh;
    public final boolean showRemainingDistance;
    public final double remainingDistanceMeters;
    public final boolean showEta;
    public final double distanceToNextStopMeters;
    public final long predictedArrivalMillis;
    public final int delayMinutes;

    private TrackingNotificationModel(Input in) {
        this.routeTitle = safe(in.routeTitle);
        this.stateLabel = safe(in.stateLabel);
        this.currentStopName = safe(in.currentStopName);
        this.nextStopName = safe(in.nextStopName);
        this.paused = in.paused;
        this.gpsUnavailable = in.gpsUnavailable;
        this.simulated = in.simulated;
        this.simulationFeedActive = in.simulated && in.simulationFeedActive;
        this.detailed = in.detailedNotification;
        this.activeTracking = in.activeTracking;
        boolean hasNext = !nextStopName.isEmpty();
        boolean finiteDistance = !Double.isNaN(in.distanceToNextStopMeters)
                && Double.isFinite(in.distanceToNextStopMeters)
                && in.distanceToNextStopMeters >= 0.0;
        this.distanceToNextStopMeters = finiteDistance ? in.distanceToNextStopMeters : Double.NaN;
        this.showDistance = in.detailedNotification
                && hasNext
                && finiteDistance
                && !in.gpsUnavailable;
        boolean finiteSpeed = !Double.isNaN(in.speedKmh)
                && Double.isFinite(in.speedKmh)
                && in.speedKmh >= 0.0;
        this.speedKmh = finiteSpeed ? in.speedKmh : Double.NaN;
        this.showSpeed = finiteSpeed
                && in.activeTracking
                && !in.paused
                && !in.gpsUnavailable;
        boolean finiteRemaining = !Double.isNaN(in.remainingDistanceMeters)
                && Double.isFinite(in.remainingDistanceMeters)
                && in.remainingDistanceMeters >= 0.0;
        this.remainingDistanceMeters = finiteRemaining
                ? in.remainingDistanceMeters : Double.NaN;
        this.showRemainingDistance = finiteRemaining
                && in.detailedNotification
                && in.activeTracking
                && !in.paused
                && !in.gpsUnavailable;
        this.predictedArrivalMillis = in.predictedArrivalMillis;
        boolean reliableSource = in.predictionSource != null
                && in.predictionSource != EtaEstimateSource.UNAVAILABLE;
        this.showEta = in.detailedNotification
                && in.activeTracking
                && !in.paused
                && !in.gpsUnavailable
                && in.predictedArrivalMillis > 0L
                && reliableSource
                && in.predictionConfidence >= MIN_RELIABLE_CONFIDENCE;
        if (this.showEta && in.accumulatedDelaySec >= 60L) {
            this.delayMinutes = Math.max(1, (int) Math.round(in.accumulatedDelaySec / 60.0));
        } else {
            this.delayMinutes = 0;
        }
    }

    public static TrackingNotificationModel from(Input input) {
        return new TrackingNotificationModel(input != null ? input : new Input());
    }

    private static String safe(String value) {
        return value != null ? value.trim() : "";
    }
}
