package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Serializable;

/**
 * One locally persisted recent route search with the real selected endpoints.
 */
public final class RecentSearch implements Serializable {

    private static final long serialVersionUID = 1L;

    @NonNull
    public final SearchEndpoint source;

    @NonNull
    public final SearchEndpoint destination;

    public RecentSearch(@NonNull SearchEndpoint source, @NonNull SearchEndpoint destination) {
        this.source = source;
        this.destination = destination;
    }

    public boolean sameEndpoints(@Nullable RecentSearch other) {
        if (other == null) {
            return false;
        }
        return source.samePlaceAs(other.source) && destination.samePlaceAs(other.destination);
    }

    @NonNull
    public String label() {
        return source.label + " \u2192 " + destination.label;
    }
}
