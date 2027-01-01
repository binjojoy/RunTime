package com.titandev.runtime;

import com.titandev.runtime.domain.NetworkReachability;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NetworkReachabilityTest {

    @Test
    public void internetCapabilityAloneIsNotTreatedAsOnline() {
        assertFalse(NetworkReachability.isOnline(true, true, false, false));
    }

    @Test
    public void validatedInternetNetworkIsOnline() {
        assertTrue(NetworkReachability.isOnline(true, true, true, false));
    }

    @Test
    public void missingActiveNetworkIsOffline() {
        assertFalse(NetworkReachability.isOnline(false, true, true, false));
    }

    @Test
    public void networkWithoutInternetCapabilityIsOffline() {
        assertFalse(NetworkReachability.isOnline(true, false, true, false));
    }

    @Test
    public void localOsmOverrideStaysReachableWithoutValidatedInternet() {
        assertTrue(NetworkReachability.isOnline(true, true, false, true));
        assertTrue(NetworkReachability.isOnline(false, false, false, true));
    }

    @Test
    public void localOsmOverrideIsNotConfiguredInNormalUnitTestBuild() {
        assertFalse(com.titandev.runtime.data.map.OsmMapProvider
                .isLocalOsmOverrideConfigured());
    }
}
