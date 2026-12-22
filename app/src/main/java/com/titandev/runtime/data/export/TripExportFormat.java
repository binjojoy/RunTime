package com.titandev.runtime.data.export;

import androidx.annotation.NonNull;

/**
 * Local-only journey export formats. Each format is written through Android's Storage Access
 * Framework only when the user chooses an export destination; nothing is uploaded or synced.
 */
public enum TripExportFormat {
    CSV("text/csv", "csv"),
    JSON("application/json", "json"),
    TEXT("text/plain", "txt"),
    ZIP("application/zip", "zip");

    @NonNull
    public final String mimeType;

    @NonNull
    public final String extension;

    TripExportFormat(@NonNull String mimeType, @NonNull String extension) {
        this.mimeType = mimeType;
        this.extension = extension;
    }
}
