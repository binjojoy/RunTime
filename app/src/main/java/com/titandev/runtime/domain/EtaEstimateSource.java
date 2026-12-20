package com.titandev.runtime.domain;

/**
 * Source of the latest arrival estimate stored with a trip or stop prediction.
 */
public enum EtaEstimateSource {
    MAP_BASELINE,
    SERVICE_CLASS_BASELINE,
    HISTORICAL_PATTERN,
    LIVE_GPS_ADJUSTED,
    UNAVAILABLE
}
