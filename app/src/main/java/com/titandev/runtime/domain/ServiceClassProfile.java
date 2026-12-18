package com.titandev.runtime.domain;

import java.util.EnumMap;
import java.util.Map;

/**
 * Pure-Java cruise factor and default dwell-time profiles for each {@link ServiceClass}.
 */
public final class ServiceClassProfile {

    private static final Map<ServiceClass, ServiceClassProfile> PROFILES = new EnumMap<>(ServiceClass.class);

    static {
        PROFILES.put(ServiceClass.ORD, new ServiceClassProfile(ServiceClass.ORD, "Ordinary", 0.62, 25));
        PROFILES.put(ServiceClass.FSLS, new ServiceClassProfile(ServiceClass.FSLS, "Fare Stage Limited Stop", 0.72, 45));
        PROFILES.put(ServiceClass.LS, new ServiceClassProfile(ServiceClass.LS, "Limited Stop", 0.75, 40));
        PROFILES.put(ServiceClass.FP, new ServiceClassProfile(ServiceClass.FP, "Fast Passenger", 0.82, 90));
        PROFILES.put(ServiceClass.TT, new ServiceClassProfile(ServiceClass.TT, "Town to Town", 0.78, 30));
        PROFILES.put(ServiceClass.SF, new ServiceClassProfile(ServiceClass.SF, "Super Fast", 0.88, 120));
    }

    private final ServiceClass serviceClass;
    private final String displayLabel;
    private final double cruiseFactor;
    private final int defaultDwellSec;

    private ServiceClassProfile(ServiceClass serviceClass, String displayLabel, double cruiseFactor, int defaultDwellSec) {
        this.serviceClass = serviceClass;
        this.displayLabel = displayLabel;
        this.cruiseFactor = cruiseFactor;
        this.defaultDwellSec = defaultDwellSec;
    }

    public static ServiceClassProfile of(ServiceClass serviceClass) {
        if (serviceClass == null) {
            return PROFILES.get(ServiceClass.ORD);
        }
        return PROFILES.get(serviceClass);
    }

    public ServiceClass getServiceClass() {
        return serviceClass;
    }

    public String getDisplayLabel() {
        return displayLabel;
    }

    public double getCruiseFactor() {
        return cruiseFactor;
    }

    public int getDefaultDwellSec() {
        return defaultDwellSec;
    }

    /**
     * Determines whether a bus of this service class normally stops at the given stop.
     */
    public boolean stopsAt(StopType stopType, boolean isFareStage) {
        if (stopType == StopType.STAND) {
            return true;
        }
        switch (serviceClass) {
            case ORD:
                return true;
            case FSLS:
                return stopType == StopType.MAJOR_HUB || isFareStage;
            case LS:
                return stopType == StopType.MAJOR_HUB || isFareStage;
            case FP:
                return stopType == StopType.MAJOR_HUB;
            case TT:
                return stopType == StopType.MAJOR_HUB;
            case SF:
                return stopType == StopType.MAJOR_HUB;
            default:
                return true;
        }
    }

    /**
     * Returns expected dwell in seconds when stopping at a stop of the given type.
     */
    public int expectedDwellSec(StopType stopType, boolean isFareStage, int stopOverrideDwellSec) {
        if (!stopsAt(stopType, isFareStage)) {
            return 0;
        }
        if (stopOverrideDwellSec > 0) {
            return stopOverrideDwellSec;
        }
        return defaultDwellSec;
    }

    /**
     * Scales an OSRM car baseline duration (seconds) by the service class cruise factor.
     * Note: faster service classes have higher cruiseFactor, so carBaseline / cruiseFactor gives
     * realistic bus running time (e.g., SF 0.88 is faster than ORD 0.62).
     */
    public long computeRunningDurationSec(long carBaselineDurationSec) {
        if (carBaselineDurationSec <= 0) {
            return 0L;
        }
        return Math.round(carBaselineDurationSec / cruiseFactor);
    }
}
