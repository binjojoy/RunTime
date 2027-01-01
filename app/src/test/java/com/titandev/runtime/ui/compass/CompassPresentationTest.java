package com.titandev.runtime.ui.compass;

import com.titandev.runtime.domain.GeoMath;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CompassPresentationTest {

    private static final double ORIGIN_LAT = 10.1000;
    private static final double ORIGIN_LON = 76.3000;
    private static final double EAST_LAT = 10.1000;
    private static final double EAST_LON = 76.3100;

    private static CompassPresentation.Input liveInput() {
        CompassPresentation.Input in = new CompassPresentation.Input();
        in.hasSession = true;
        in.isTracking = true;
        in.gpsAvailable = true;
        in.trackingQualityOk = true;
        in.speedKmh = 48.0;
        in.gpsAccuracyMeters = 4.0;
        in.distanceToNextStopMeters = 4200.0;
        in.currentLatitude = ORIGIN_LAT;
        in.currentLongitude = ORIGIN_LON;
        in.currentLocationTimestampMillis = 100_000L;
        in.snapshotTimestampMillis = 104_000L;
        in.nextStopName = "Perumbavoor";
        in.nextStopHasCoordinates = true;
        in.nextStopLatitude = EAST_LAT;
        in.nextStopLongitude = EAST_LON;
        in.finalStopName = "Kothamangalam";
        in.sessionLabel = "KSRTC FP \u00b7 A7501";
        return in;
    }

    @Test
    public void noSession_showsHonestInactiveStateAndNoMetrics() {
        CompassPresentation result = CompassPresentation.evaluate(new CompassPresentation.Input());

        assertEquals(CompassPresentation.State.NO_SESSION, result.state);
        assertEquals("No active live trip", result.subtitle);
        assertEquals("Compass inactive", result.roleLabel);
        assertEquals("No active session", result.headingText);
        assertTrue(result.headingMuted);
        assertEquals("Direction & compass is available during a live trip", result.targetText);
        assertFalse(result.showNeedle);
        assertFalse(result.showMetrics);
        assertEquals(CompassPresentation.NoticeKind.NO_SESSION, result.noticeKind);
    }

    @Test
    public void liveBearing_usesGeometricBearingToNextStopNotGpsCourseOrHeading() {
        CompassPresentation.Input in = liveInput();
        // A deliberately different GPS course must not be used as the target pointer.
        in.gpsCourseDegrees = 270.0;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.LIVE, result.state);
        assertEquals("KSRTC FP \u00b7 A7501 \u00b7 Live snapshot", result.subtitle);
        assertEquals("Bearing to next stop", result.roleLabel);
        assertTrue(result.showNeedle);
        assertTrue(result.bearingIsGeometric);
        double expectedBearing = GeoMath.initialBearingDegrees(
                ORIGIN_LAT, ORIGIN_LON, EAST_LAT, EAST_LON);
        assertEquals(expectedBearing, result.needleBearingDegrees, 1e-6);
        assertTrue(expectedBearing > 89.0 && expectedBearing < 91.0);
        assertEquals(CompassPresentation.formatHeading(expectedBearing), result.headingText);
        assertEquals("Perumbavoor", result.targetText);
        assertTrue(result.showMetrics);
        assertEquals("4.2 km", result.distanceText);
        assertTrue(result.distancePrimary);
        assertEquals("48 km/h", result.speedText);
        assertEquals("\u00b14 m", result.accuracyText);
        assertEquals(CompassPresentation.NoticeKind.NONE, result.noticeKind);
    }

    @Test
    public void staleFix_isUnavailable() {
        CompassPresentation.Input in = liveInput();
        in.snapshotTimestampMillis = in.currentLocationTimestampMillis
                + CompassPresentation.MAX_FIX_AGE_MILLIS + 1L;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.WEAK_GPS, result.state);
        assertFalse(result.showNeedle);
        assertTrue(result.headingMuted);
        assertEquals("Direction unavailable", result.headingText);
        assertEquals("Waiting for a reliable GPS fix", result.targetText);
        assertEquals("--", result.distanceText);
        assertEquals("--", result.speedText);
        assertEquals(CompassPresentation.NoticeKind.WEAK_GPS, result.noticeKind);
    }

    @Test
    public void invalidOrNonFiniteCoordinates_areUnavailable() {
        CompassPresentation.Input nanLat = liveInput();
        nanLat.currentLatitude = Double.NaN;
        assertEquals(CompassPresentation.State.WEAK_GPS,
                CompassPresentation.evaluate(nanLat).state);

        CompassPresentation.Input infiniteLon = liveInput();
        infiniteLon.currentLongitude = Double.POSITIVE_INFINITY;
        assertEquals(CompassPresentation.State.WEAK_GPS,
                CompassPresentation.evaluate(infiniteLon).state);

        CompassPresentation.Input zeroPlaceholder = liveInput();
        zeroPlaceholder.currentLatitude = 0.0;
        zeroPlaceholder.currentLongitude = 0.0;
        assertEquals(CompassPresentation.State.WEAK_GPS,
                CompassPresentation.evaluate(zeroPlaceholder).state);

        CompassPresentation.Input badAccuracy = liveInput();
        badAccuracy.gpsAccuracyMeters = 101.0;
        assertEquals(CompassPresentation.State.WEAK_GPS,
                CompassPresentation.evaluate(badAccuracy).state);

        CompassPresentation.Input noGps = liveInput();
        noGps.gpsAvailable = false;
        CompassPresentation noGpsResult = CompassPresentation.evaluate(noGps);
        assertEquals(CompassPresentation.State.WEAK_GPS, noGpsResult.state);
        assertFalse(noGpsResult.showNeedle);

        CompassPresentation.Input weakQuality = liveInput();
        weakQuality.trackingQualityOk = false;
        assertEquals(CompassPresentation.State.WEAK_GPS,
                CompassPresentation.evaluate(weakQuality).state);
    }

    @Test
    public void inactiveBearing_neverShowsGpsCourseAsCompassDirection() {
        CompassPresentation.Input in = liveInput();
        in.gpsCourseDegrees = 94.0;
        in.speedKmh = 0.0;
        in.currentLatitude = Double.NaN;
        in.currentLongitude = Double.NaN;
        in.currentLocationTimestampMillis = 0L;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.WEAK_GPS, result.state);
        assertFalse(result.showNeedle);
        assertTrue(Double.isNaN(result.needleBearingDegrees));
    }

    @Test
    public void noStopCoordinates_keepsValidFixMetricsButNoNeedle() {
        CompassPresentation.Input in = liveInput();
        in.nextStopHasCoordinates = false;
        in.nextStopLatitude = Double.NaN;
        in.nextStopLongitude = Double.NaN;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.NO_STOP_COORDS, result.state);
        assertFalse(result.showNeedle);
        assertTrue(result.headingMuted);
        assertEquals("Next-stop location for Perumbavoor is unavailable", result.targetText);
        assertEquals("--", result.distanceText);
        assertFalse(result.distancePrimary);
        assertEquals("48 km/h", result.speedText);
        assertEquals("\u00b14 m", result.accuracyText);
        assertEquals("KSRTC FP \u00b7 A7501 \u00b7 Live snapshot", result.subtitle);
    }

    @Test
    public void stationary_keepsGeometricBearingWithHonestHeadingNote() {
        CompassPresentation.Input in = liveInput();
        in.speedKmh = 0.0;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.STATIONARY, result.state);
        assertEquals("KSRTC FP \u00b7 A7501 \u00b7 Stationary", result.subtitle);
        assertTrue(result.showNeedle);
        assertTrue(result.bearingIsGeometric);
        assertEquals(
                "Perumbavoor \u00b7 Bus stopped (travel heading unavailable)",
                result.targetText);
        assertEquals("0 km/h", result.speedText);
    }

    @Test
    public void simulated_showsSimulatedLabelNoticeAndAccuracyText() {
        CompassPresentation.Input in = liveInput();
        in.simulated = true;
        in.speedKmh = 45.0;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.LIVE, result.state);
        assertEquals("KSRTC FP \u00b7 A7501 \u00b7 Simulated trip", result.subtitle);
        assertEquals("Simulated bearing to next stop", result.roleLabel);
        assertEquals("Simulated", result.accuracyText);
        assertEquals(CompassPresentation.NoticeKind.SIMULATED, result.noticeKind);
        assertEquals("Simulated trip active \u00b7 Compass values are simulated",
                result.noticeText);
        assertTrue(result.showNeedle);
        assertTrue(result.bearingIsGeometric);
    }

    @Test
    public void finalStop_showsArrivedStateWithoutNeedle() {
        CompassPresentation.Input in = liveInput();
        in.completed = true;
        in.atFinalStop = true;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.FINAL_STOP, result.state);
        assertEquals("KSRTC FP \u00b7 A7501 \u00b7 Route complete", result.subtitle);
        assertEquals("Journey complete", result.roleLabel);
        assertEquals("Arrived", result.headingText);
        assertFalse(result.headingMuted);
        assertEquals("At final stop \u00b7 Kothamangalam", result.targetText);
        assertFalse(result.showNeedle);
        assertEquals("0.0 km", result.distanceText);
        assertEquals("0 km/h", result.speedText);
    }

    @Test
    public void paused_hidesDirectionAndLiveMetrics() {
        CompassPresentation.Input in = liveInput();
        in.isPaused = true;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.PAUSED, result.state);
        assertEquals("KSRTC FP \u00b7 A7501 \u00b7 Paused", result.subtitle);
        assertFalse(result.showNeedle);
        assertTrue(result.headingMuted);
        assertEquals("Tracking paused", result.headingText);
        assertEquals("--", result.distanceText);
        assertEquals("--", result.speedText);
        assertEquals("Unavailable", result.accuracyText);
        assertEquals(CompassPresentation.NoticeKind.PAUSED, result.noticeKind);
    }

    @Test
    public void sessionNotTrackingYet_waitsInsteadOfShowingWeakGps() {
        CompassPresentation.Input in = liveInput();
        in.isTracking = false;
        in.isVerifying = true;
        in.gpsAvailable = false;

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.WAITING, result.state);
        assertEquals("KSRTC FP \u00b7 A7501 \u00b7 Verifying location", result.subtitle);
        assertFalse(result.showNeedle);
        assertEquals("Confirming your position along the route", result.targetText);
    }

    @Test
    public void approximateNextStop_hidesBearingAndExplainsApproximation() {
        CompassPresentation.Input in = liveInput();
        in.nextStopCoordinateStatus = "approximate_anchor";

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.NO_STOP_COORDS, result.state);
        assertFalse(result.showNeedle);
        assertTrue(result.headingMuted);
        assertEquals("Next-stop pin for Perumbavoor is approximate", result.targetText);
        assertEquals("--", result.distanceText);
        assertEquals(CompassPresentation.NoticeKind.APPROXIMATE_STOP, result.noticeKind);
        assertTrue(result.noticeText.contains("approximate"));
    }

    @Test
    public void simulatedApproximateNextStop_keepsSimulatedAndApproximateHonesty() {
        CompassPresentation.Input in = liveInput();
        in.simulated = true;
        in.nextStopCoordinateStatus = "approximate_anchor";

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.NoticeKind.APPROXIMATE_STOP, result.noticeKind);
        assertTrue(result.noticeText.contains("Simulated trip active"));
        assertTrue(result.noticeText.contains("approximate"));
        assertFalse(result.showNeedle);
    }

    @Test
    public void conflictingNextStop_requiresConfirmationBeforeShowingDirection() {
        CompassPresentation.Input in = liveInput();
        in.nextStopCoordinateStatus = "route_geometry_conflict";

        CompassPresentation result = CompassPresentation.evaluate(in);

        assertEquals(CompassPresentation.State.NO_STOP_COORDS, result.state);
        assertFalse(result.showNeedle);
        assertEquals("Next-stop pin for Perumbavoor needs confirmation", result.targetText);
        assertEquals("--", result.distanceText);
        assertEquals(CompassPresentation.NoticeKind.CONFLICT_STOP, result.noticeKind);
        assertTrue(result.noticeText.contains("needs confirmation")
                || result.noticeText.contains("Confirm"));
    }

    @Test
    public void formatting_handlesCardinalsAndUnavailableValues() {
        assertEquals("0\u00b0 N", CompassPresentation.formatHeading(0.0));
        assertEquals("94\u00b0 E", CompassPresentation.formatHeading(94.0));
        assertEquals("359\u00b0 N", CompassPresentation.formatHeading(359.4));
        assertEquals("Direction unavailable", CompassPresentation.formatHeading(Double.NaN));
        assertEquals("4.2 km", CompassPresentation.formatDistance(4200.0));
        assertEquals("420 m", CompassPresentation.formatDistance(420.0));
        assertEquals("--", CompassPresentation.formatDistance(-1.0));
        assertEquals("48 km/h", CompassPresentation.formatSpeed(47.6));
        assertEquals("--", CompassPresentation.formatSpeed(Double.NaN));
        assertEquals("Unavailable", CompassPresentation.formatAccuracy(Double.NaN, false));
        assertEquals("Simulated", CompassPresentation.formatAccuracy(4.0, true));
    }
}
