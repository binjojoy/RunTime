package com.titandev.runtime;

import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.TrackingNotificationModel;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TrackingNotificationModelTest {

    private static TrackingNotificationModel.Input reliableInput() {
        TrackingNotificationModel.Input input = new TrackingNotificationModel.Input();
        input.routeTitle = "  Route One  ";
        input.stateLabel = "Moving";
        input.currentStopName = "Current Stop";
        input.nextStopName = "Next Stop";
        input.activeTracking = true;
        input.detailedNotification = true;
        input.distanceToNextStopMeters = 420.0;
        input.predictedArrivalMillis = 1_700_000_000_000L;
        input.predictionSource = EtaEstimateSource.SERVICE_CLASS_BASELINE;
        input.predictionConfidence = 0.5;
        input.accumulatedDelaySec = 120L;
        return input;
    }

    @Test
    public void reliablePrediction_showsDistanceEtaAndDelay() {
        TrackingNotificationModel model = TrackingNotificationModel.from(reliableInput());

        assertEquals("Route One", model.routeTitle);
        assertTrue(model.showDistance);
        assertTrue(model.showEta);
        assertEquals(2, model.delayMinutes);
        assertEquals(420.0, model.distanceToNextStopMeters, 0.001);
        assertEquals(1_700_000_000_000L, model.predictedArrivalMillis);
    }

    @Test
    public void lowConfidenceOrUnavailableSource_hidesEtaAndDelay() {
        TrackingNotificationModel.Input lowConfidence = reliableInput();
        lowConfidence.predictionConfidence = 0.49;
        TrackingNotificationModel lowModel = TrackingNotificationModel.from(lowConfidence);
        assertFalse(lowModel.showEta);
        assertEquals(0, lowModel.delayMinutes);

        TrackingNotificationModel.Input unavailable = reliableInput();
        unavailable.predictionSource = EtaEstimateSource.UNAVAILABLE;
        TrackingNotificationModel unavailableModel = TrackingNotificationModel.from(unavailable);
        assertFalse(unavailableModel.showEta);
        assertEquals(0, unavailableModel.delayMinutes);
    }

    @Test
    public void pausedOrGpsUnavailableOrInactive_hidesEta() {
        TrackingNotificationModel.Input paused = reliableInput();
        paused.paused = true;
        assertFalse(TrackingNotificationModel.from(paused).showEta);

        TrackingNotificationModel.Input gpsOff = reliableInput();
        gpsOff.gpsUnavailable = true;
        TrackingNotificationModel gpsModel = TrackingNotificationModel.from(gpsOff);
        assertFalse(gpsModel.showEta);
        assertFalse(gpsModel.showDistance);

        TrackingNotificationModel.Input inactive = reliableInput();
        inactive.activeTracking = false;
        assertFalse(TrackingNotificationModel.from(inactive).showEta);
    }

    @Test
    public void detailedNotificationOff_hidesDistanceAndEta() {
        TrackingNotificationModel.Input input = reliableInput();
        input.detailedNotification = false;
        TrackingNotificationModel model = TrackingNotificationModel.from(input);
        assertFalse(model.detailed);
        assertFalse(model.showDistance);
        assertFalse(model.showEta);
        assertEquals(0, model.delayMinutes);
    }

    @Test
    public void missingNextStopOrInvalidDistance_hidesDistance() {
        TrackingNotificationModel.Input noNext = reliableInput();
        noNext.nextStopName = "   ";
        assertFalse(TrackingNotificationModel.from(noNext).showDistance);

        TrackingNotificationModel.Input nan = reliableInput();
        nan.distanceToNextStopMeters = Double.NaN;
        TrackingNotificationModel nanModel = TrackingNotificationModel.from(nan);
        assertFalse(nanModel.showDistance);
        assertTrue(Double.isNaN(nanModel.distanceToNextStopMeters));
    }

    @Test
    public void smallDelay_doesNotRoundUpToMinute() {
        TrackingNotificationModel.Input input = reliableInput();
        input.accumulatedDelaySec = 59L;
        TrackingNotificationModel model = TrackingNotificationModel.from(input);
        assertTrue(model.showEta);
        assertEquals(0, model.delayMinutes);
    }

    @Test
    public void nullInput_producesSafeEmptyModel() {
        TrackingNotificationModel model = TrackingNotificationModel.from(null);
        assertEquals("", model.routeTitle);
        assertFalse(model.showDistance);
        assertFalse(model.showEta);
        assertFalse(model.paused);
        assertFalse(model.simulated);
    }
}
