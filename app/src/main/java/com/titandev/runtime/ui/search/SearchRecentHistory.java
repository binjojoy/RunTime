package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java bounded recent-search history rules (max 5 entries, newest first, de-duplicated by
 * actual source/destination endpoints).
 */
public final class SearchRecentHistory {

    public static final int MAX_ITEMS = 5;

    private SearchRecentHistory() {
    }

    @NonNull
    public static List<RecentSearch> add(
            @Nullable List<RecentSearch> current,
            @NonNull RecentSearch item) {
        List<RecentSearch> updated = new ArrayList<>();
        updated.add(item);
        if (current != null) {
            for (RecentSearch existing : current) {
                if (existing == null || existing.sameEndpoints(item)) {
                    continue;
                }
                if (updated.size() >= MAX_ITEMS) {
                    break;
                }
                updated.add(existing);
            }
        }
        return Collections.unmodifiableList(updated);
    }

    @NonNull
    public static List<RecentSearch> sanitize(@Nullable List<RecentSearch> current) {
        List<RecentSearch> result = new ArrayList<>();
        if (current == null) {
            return result;
        }
        for (RecentSearch item : current) {
            if (item == null || !item.source.isValid() || !item.destination.isValid()
                    || item.source.samePlaceAs(item.destination)) {
                continue;
            }
            boolean duplicate = false;
            for (RecentSearch accepted : result) {
                if (accepted.sameEndpoints(item)) {
                    duplicate = true;
                    break;
                }
            }
            if (duplicate) {
                continue;
            }
            result.add(item);
            if (result.size() >= MAX_ITEMS) {
                break;
            }
        }
        return result;
    }
}
