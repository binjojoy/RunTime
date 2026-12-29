package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java suggestion composition for the Search endpoint fields.
 *
 * <p>Local saved/catalogue candidates are always shown first. Explicit user-submitted online
 * results are appended only when they are mapped and are not already present locally; online
 * lookup is never triggered from this class so the public Nominatim rate-limit contract stays
 * intact.</p>
 */
public final class SearchAutocompleteEngine {

    private SearchAutocompleteEngine() {
    }

    @NonNull
    public static List<SearchEndpoint> merge(
            @Nullable List<SearchEndpoint> localCandidates,
            @Nullable List<SearchEndpoint> onlineCandidates) {
        List<SearchEndpoint> merged = new ArrayList<>();
        appendUnique(merged, localCandidates);
        appendUnique(merged, onlineCandidates);
        return Collections.unmodifiableList(merged);
    }

    private static void appendUnique(
            @NonNull List<SearchEndpoint> target,
            @Nullable List<SearchEndpoint> candidates) {
        if (candidates == null) {
            return;
        }
        for (SearchEndpoint candidate : candidates) {
            if (candidate == null || !candidate.isValid()) {
                continue;
            }
            boolean duplicate = false;
            for (SearchEndpoint existing : target) {
                if (existing.samePlaceAs(candidate)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                target.add(candidate);
            }
        }
    }
}
