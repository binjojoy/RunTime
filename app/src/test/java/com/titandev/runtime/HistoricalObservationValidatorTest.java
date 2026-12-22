package com.titandev.runtime;

import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HistoricalObservationValidator;
import com.titandev.runtime.domain.ServiceClass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class HistoricalObservationValidatorTest {

    private static final long DEPARTURE = 1_700_000_000_000L;

    @Test
    public void validCompletedStopObservationProducesSample() {
        EtaPredictionEngine.HistoricalStopSample sample =
                HistoricalObservationValidator.toSample(
                        "stop-1",
                        DEPARTURE,
                        DEPARTURE + 3_600_000L,
                        DEPARTURE + 600_000L,
                        DEPARTURE + 640_000L,
                        ServiceClass.ORD,
                        3,
                        450,
                        false);

        assertNotNull(sample);
        assertEquals("stop-1", sample.stopId);
        assertEquals(600L, sample.elapsedFromOriginSec);
        assertEquals(40L, sample.dwellSec);
        assertEquals(ServiceClass.ORD, sample.serviceClass);
        assertEquals(3, sample.dayOfWeek);
        assertEquals(450, sample.departureMinuteOfDay);
    }

    @Test
    public void observationBeforeDepartureIsRejectedInsteadOfClampedToZero() {
        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE + 3_600_000L,
                DEPARTURE - 30_000L,
                0L,
                ServiceClass.ORD,
                3,
                450,
                false));
    }

    @Test
    public void observationAfterCompletionOrInvalidCompletionIsRejected() {
        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE + 3_600_000L,
                DEPARTURE + 3_700_000L,
                0L,
                ServiceClass.ORD,
                3,
                450,
                false));

        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE,
                DEPARTURE + 10_000L,
                0L,
                ServiceClass.ORD,
                3,
                450,
                false));
    }

    @Test
    public void manuallyEditedInconsistentOrInvalidMetadataSamplesAreRejected() {
        // Manually edited stop log.
        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE + 3_600_000L,
                DEPARTURE + 600_000L,
                0L,
                ServiceClass.ORD,
                3,
                450,
                true));

        // Leave timestamp earlier than reach timestamp.
        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE + 3_600_000L,
                DEPARTURE + 600_000L,
                DEPARTURE + 500_000L,
                ServiceClass.ORD,
                3,
                450,
                false));

        // Missing class / invalid day / out-of-range departure minute.
        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE + 3_600_000L,
                DEPARTURE + 600_000L,
                0L,
                null,
                3,
                450,
                false));
        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE + 3_600_000L,
                DEPARTURE + 600_000L,
                0L,
                ServiceClass.ORD,
                8,
                450,
                false));
        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE + 3_600_000L,
                DEPARTURE + 600_000L,
                0L,
                ServiceClass.ORD,
                3,
                1440,
                false));
    }

    @Test
    public void unobservedLeaveTimestampIsAcceptedWithZeroDwell() {
        EtaPredictionEngine.HistoricalStopSample sample =
                HistoricalObservationValidator.toSample(
                        "stop-1",
                        DEPARTURE,
                        DEPARTURE + 3_600_000L,
                        DEPARTURE + 600_000L,
                        0L,
                        ServiceClass.LS,
                        3,
                        450,
                        false);

        assertNotNull(sample);
        assertEquals(600L, sample.elapsedFromOriginSec);
        assertEquals(0L, sample.dwellSec);
        assertEquals(ServiceClass.LS, sample.serviceClass);
    }

    @Test
    public void inferredPassageObservationIsRejected() {
        assertNull(HistoricalObservationValidator.toSample(
                "stop-1",
                DEPARTURE,
                DEPARTURE + 3_600_000L,
                DEPARTURE + 600_000L,
                DEPARTURE + 640_000L,
                ServiceClass.ORD,
                3,
                450,
                false,
                true));
    }
}
