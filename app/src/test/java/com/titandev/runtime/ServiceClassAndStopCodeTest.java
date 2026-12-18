package com.titandev.runtime;

import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ServiceClassAndStopCodeTest {

    @Test
    public void ordVsSfBaselines_sfIsSignificantlyFasterThanOrd() {
        ServiceClassProfile ord = ServiceClassProfile.of(ServiceClass.ORD);
        ServiceClassProfile sf = ServiceClassProfile.of(ServiceClass.SF);

        long carBaselineSec = 1800L; // 30 min car baseline
        long ordRunSec = ord.computeRunningDurationSec(carBaselineSec);
        long sfRunSec = sf.computeRunningDurationSec(carBaselineSec);

        assertTrue(sfRunSec < ordRunSec);
        assertTrue(ord.stopsAt(StopType.PASSING_STOP, false));
        assertFalse(sf.stopsAt(StopType.PASSING_STOP, false));
        assertTrue(sf.stopsAt(StopType.MAJOR_HUB, false));
        assertEquals(25, ord.getDefaultDwellSec());
        assertEquals(120, sf.getDefaultDwellSec());
    }

    @Test
    public void stopCodeRules_passingStopAlwaysNull_standGetsCodeAndCompactHeader() {
        assertNull(GeoMath.suggestStopCode("North Junction Passing Stop", StopType.PASSING_STOP));

        String originCode = GeoMath.suggestStopCode("Central Bus Stand", StopType.STAND);
        String destCode = GeoMath.suggestStopCode("East Market Hub", StopType.MAJOR_HUB);
        assertNotNull(originCode);
        assertNotNull(destCode);

        String compactHeader = GeoMath.formatCompactCorridorHeader(
                "Central Bus Stand", originCode, StopType.STAND,
                "East Market Hub", destCode, StopType.MAJOR_HUB);
        assertEquals(originCode + " -> " + destCode, compactHeader);

        String passingLabel = GeoMath.formatCompactStopLabel("Passing Stop Alpha", "SHOULD_IGNORE", StopType.PASSING_STOP);
        assertEquals("Passing Stop Alpha", passingLabel);
    }
}
