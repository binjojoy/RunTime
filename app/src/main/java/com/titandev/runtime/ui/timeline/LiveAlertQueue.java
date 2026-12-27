package com.titandev.runtime.ui.timeline;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java episode queue behind the live-timeline alert stack.
 *
 * <ul>
 *   <li>Alerts are deduplicated by their stable {@link LiveAlert#key}.</li>
 *   <li>A changed value in the same episode updates the existing alert in place and keeps its
 *       position; a brand-new episode is placed above older alerts.</li>
 *   <li>Dismissing removes only that key and is remembered while the episode remains active.
 *       When the episode ends the dismissal is forgotten so a later episode can be shown.</li>
 *   <li>The queue lives in memory only and resets when the trip/session identity changes, so
 *       stale informational alerts are never persisted across process death.</li>
 * </ul>
 */
public final class LiveAlertQueue {

    @NonNull
    private String sessionKey = "";
    /** Newest-first active episode keys (including dismissed episodes until they disappear). */
    @NonNull
    private final List<String> order = new ArrayList<>();
    @NonNull
    private final Map<String, LiveAlert> episodes = new HashMap<>();
    @NonNull
    private final Set<String> dismissedKeys = new HashSet<>();

    /**
     * Applies the latest derived candidates for the given session.
     *
     * @param sessionKey stable identity of the active trip/session; a different value resets the
     *                   queue and its dismissal memory
     * @param candidates current alert candidates in deterministic priority order
     * @param now        monotonic timestamp used for creation/update times
     * @return visible alerts, newest episode first, excluding dismissed episodes
     */
    @NonNull
    public List<LiveAlert> apply(
            @Nullable String sessionKey,
            @Nullable List<LiveAlert> candidates,
            long now) {
        String safeSession = sessionKey != null ? sessionKey : "";
        if (!safeSession.equals(this.sessionKey)) {
            reset();
            this.sessionKey = safeSession;
        }

        // Deduplicate candidates by key while preserving first-seen candidate order.
        Map<String, LiveAlert> deduped = new LinkedHashMap<>();
        if (candidates != null) {
            for (LiveAlert candidate : candidates) {
                if (candidate == null || candidate.key.trim().isEmpty()) {
                    continue;
                }
                if (!deduped.containsKey(candidate.key)) {
                    deduped.put(candidate.key, candidate);
                } else {
                    // Keep the original order but let the later value win for the same episode.
                    deduped.put(candidate.key, candidate);
                }
            }
        }

        Set<String> candidateKeys = deduped.keySet();
        // Forget dismissals and episodes that are no longer active.
        dismissedKeys.retainAll(candidateKeys);
        order.removeIf(key -> !candidateKeys.contains(key));
        episodes.keySet().retainAll(candidateKeys);

        // Update existing episodes in place and collect new episodes in candidate order.
        List<String> newKeys = new ArrayList<>();
        for (Map.Entry<String, LiveAlert> entry : deduped.entrySet()) {
            String key = entry.getKey();
            LiveAlert candidate = entry.getValue();
            LiveAlert existing = episodes.get(key);
            if (existing != null) {
                if (existing.sameContent(candidate)) {
                    continue;
                }
                episodes.put(key, new LiveAlert(
                        existing.key,
                        candidate.category,
                        candidate.severity,
                        candidate.message,
                        existing.createdAtMillis,
                        Math.max(now, existing.createdAtMillis),
                        candidate.dismissible,
                        candidate.actionId,
                        candidate.actionLabel));
            } else {
                episodes.put(key, new LiveAlert(
                        candidate.key,
                        candidate.category,
                        candidate.severity,
                        candidate.message,
                        now,
                        now,
                        candidate.dismissible,
                        candidate.actionId,
                        candidate.actionLabel));
                newKeys.add(key);
            }
        }

        // A new episode goes above older episodes; simultaneous new candidates keep their
        // deterministic candidate order at the top.
        if (!newKeys.isEmpty()) {
            order.addAll(0, newKeys);
        }
        // Defensive: make sure ordering contains exactly the active keys once.
        if (order.size() != episodes.size() || !order.containsAll(episodes.keySet())) {
            List<String> repaired = new ArrayList<>(order);
            for (String key : episodes.keySet()) {
                if (!repaired.contains(key)) {
                    repaired.add(key);
                }
            }
            order.clear();
            order.addAll(repaired);
        }

        return visibleLocked();
    }

    /** Dismisses a single visible alert. Returns true when the alert was currently visible. */
    public boolean dismiss(@Nullable String key, long now) {
        if (key == null) {
            return false;
        }
        LiveAlert alert = episodes.get(key);
        if (alert == null || !alert.dismissible || dismissedKeys.contains(key)) {
            return false;
        }
        dismissedKeys.add(key);
        return true;
    }

    @NonNull
    public List<LiveAlert> getVisible() {
        return visibleLocked();
    }

    public boolean isDismissed(@Nullable String key) {
        return key != null && dismissedKeys.contains(key);
    }

    public boolean hasActiveEpisode(@Nullable String key) {
        return key != null && episodes.containsKey(key);
    }

    public int activeEpisodeCount() {
        return episodes.size();
    }

    @Nullable
    public String getSessionKey() {
        return sessionKey;
    }

    public void reset() {
        order.clear();
        episodes.clear();
        dismissedKeys.clear();
        sessionKey = "";
    }

    @NonNull
    private List<LiveAlert> visibleLocked() {
        if (order.isEmpty()) {
            return Collections.emptyList();
        }
        List<LiveAlert> visible = new ArrayList<>(order.size());
        for (String key : order) {
            if (dismissedKeys.contains(key)) {
                continue;
            }
            LiveAlert alert = episodes.get(key);
            if (alert != null) {
                visible.add(alert);
            }
        }
        return Collections.unmodifiableList(visible);
    }
}
