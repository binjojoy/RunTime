package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Optional external traffic evidence for a location/time window.
 *
 * <p>RunTime currently has no live traffic feed. GPS speed alone can never produce a
 * trustworthy instance of this type: callers must only create {@link #confirmedExternal}
 * from a real, identified external source. The default is {@link #NONE}, which means
 * stationary or slow GPS readings are classified as halt/congestion estimates only.</p>
 */
public final class TrafficEvidence {

    public enum Source {
        NONE,
        EXTERNAL_CONFIRMED
    }

    public static final TrafficEvidence NONE =
            new TrafficEvidence(Source.NONE, "", 0L);

    @NonNull
    public final Source source;
    @NonNull
    public final String sourceLabel;
    public final long observedAtMillis;

    private TrafficEvidence(
            @NonNull Source source,
            @NonNull String sourceLabel,
            long observedAtMillis) {
        this.source = source;
        this.sourceLabel = sourceLabel;
        this.observedAtMillis = observedAtMillis;
    }

    /**
     * Creates evidence only for a real external traffic source with a non-empty label.
     * Returns {@link #NONE} when the label is missing.
     */
    @NonNull
    public static TrafficEvidence confirmedExternal(
            @Nullable String sourceLabel, long observedAtMillis) {
        String clean = sourceLabel != null ? sourceLabel.trim() : "";
        if (clean.isEmpty()) {
            return NONE;
        }
        return new TrafficEvidence(Source.EXTERNAL_CONFIRMED, clean, observedAtMillis);
    }

    public boolean isTrustworthy() {
        return source == Source.EXTERNAL_CONFIRMED && !sourceLabel.isEmpty();
    }
}
