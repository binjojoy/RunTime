package com.titandev.runtime.ui.timeline;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * Typed, immutable item in the live-timeline alert queue.
 *
 * <p>{@link #key} is the stable episode identity: continuous state changes inside one episode
 * (for example a traffic delay moving from 3 to 4 minutes at the same stop) must keep the same
 * key and update the message in place. A new episode always gets a new key and is placed above
 * older alerts by {@link LiveAlertQueue}.</p>
 */
public final class LiveAlert {

    /** Optional action identifier: resumes a paused live tracking session. */
    @NonNull
    public static final String ACTION_RESUME = "resume";

    public enum Category {
        OFF_ROUTE,
        REJOIN_VERIFICATION,
        GPS_UNAVAILABLE,
        GPS_RESTORED,
        TRAFFIC,
        UNEXPECTED_HALT,
        SLOW,
        PAUSED,
        SIMULATED,
        VERIFYING,
        NOTICE,
        OTHER
    }

    public enum Severity {
        ERROR,
        WARNING,
        NEUTRAL,
        SUCCESS
    }

    @NonNull
    public final String key;
    @NonNull
    public final Category category;
    @NonNull
    public final Severity severity;
    @NonNull
    public final String message;
    public final long createdAtMillis;
    public final long updatedAtMillis;
    public final boolean dismissible;
    @Nullable
    public final String actionId;
    @Nullable
    public final String actionLabel;

    public LiveAlert(
            @NonNull String key,
            @NonNull Category category,
            @NonNull Severity severity,
            @NonNull String message,
            long createdAtMillis,
            long updatedAtMillis,
            boolean dismissible,
            @Nullable String actionId,
            @Nullable String actionLabel) {
        this.key = key != null ? key : "";
        this.category = category != null ? category : Category.OTHER;
        this.severity = severity != null ? severity : Severity.NEUTRAL;
        this.message = message != null ? message : "";
        this.createdAtMillis = createdAtMillis;
        this.updatedAtMillis = updatedAtMillis;
        this.dismissible = dismissible;
        this.actionId = actionId;
        this.actionLabel = actionLabel;
    }

    /**
     * Creates a candidate described by the current domain snapshot. The queue assigns creation /
     * update timestamps and fills in the episode identity.
     */
    public static LiveAlert candidate(
            @NonNull String key,
            @NonNull Category category,
            @NonNull Severity severity,
            @NonNull String message,
            boolean dismissible,
            @Nullable String actionId,
            @Nullable String actionLabel) {
        return new LiveAlert(key, category, severity, message, 0L, 0L,
                dismissible, actionId, actionLabel);
    }

    public static LiveAlert candidate(
            @NonNull String key,
            @NonNull Category category,
            @NonNull Severity severity,
            @NonNull String message) {
        return candidate(key, category, severity, message, true, null, null);
    }

    LiveAlert withTimestamps(long createdAt, long updatedAt) {
        return new LiveAlert(key, category, severity, message, createdAt, updatedAt,
                dismissible, actionId, actionLabel);
    }

    boolean sameContent(@NonNull LiveAlert other) {
        return severity == other.severity
                && category == other.category
                && dismissible == other.dismissible
                && message.equals(other.message)
                && Objects.equals(actionId, other.actionId)
                && Objects.equals(actionLabel, other.actionLabel);
    }

    @NonNull
    public String accessibilityDescription() {
        return message;
    }
}
