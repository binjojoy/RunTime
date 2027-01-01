package com.titandev.runtime.domain;

/**
 * Pure-Java connectivity decision shared by the online map screens.
 *
 * <p>A network that only advertises {@code NET_CAPABILITY_INTERNET} is not treated as
 * usable: captive portals and broken Wi-Fi commonly report that capability before Android
 * has validated real internet access. The debug-only local OSM override is exempt because
 * the PC-local mock is reachable over {@code adb reverse} even when the device has no
 * validated internet connection.</p>
 */
public final class NetworkReachability {

    private NetworkReachability() {
    }

    public static boolean isOnline(
            boolean hasActiveNetwork,
            boolean hasInternetCapability,
            boolean hasValidatedCapability,
            boolean localOsmOverrideConfigured) {
        if (localOsmOverrideConfigured) {
            return true;
        }
        return hasActiveNetwork && hasInternetCapability && hasValidatedCapability;
    }
}
