package com.titandev.runtime.data.local.model;

import androidx.annotation.Nullable;
import androidx.room.Embedded;

import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;

/**
 * Read model joining a pending suggestion with local route and stop labels.
 */
public class JourneySuggestionRow {

    @Embedded
    public JourneySuggestionEntity suggestion;

    @Nullable
    public String routeName;

    @Nullable
    public String originStopName;

    @Nullable
    public String originStopCode;

    @Nullable
    public String destinationStopName;

    @Nullable
    public String destinationStopCode;
}
