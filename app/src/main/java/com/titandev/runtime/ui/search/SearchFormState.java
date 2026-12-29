package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure-Java form state for the Search screen: holds the typed text plus the real selected
 * endpoint objects so selection, swap, clear and validation can be unit-tested without views.
 */
public final class SearchFormState {

    public enum ValidationCode {
        OK,
        BOTH_BLANK,
        SOURCE_BLANK,
        DEST_BLANK,
        SOURCE_AMBIGUOUS,
        SOURCE_UNRESOLVED,
        DEST_AMBIGUOUS,
        DEST_UNRESOLVED,
        SAME_ENDPOINT
    }

    public enum Field {
        NONE,
        BOTH,
        SOURCE,
        DEST
    }

    public static final class ValidationResult {
        @NonNull
        public final ValidationCode code;
        @NonNull
        public final Field field;

        ValidationResult(@NonNull ValidationCode code, @NonNull Field field) {
            this.code = code;
            this.field = field;
        }

        public boolean isValid() {
            return code == ValidationCode.OK;
        }
    }

    @NonNull
    private String sourceText = "";

    @NonNull
    private String destinationText = "";

    @Nullable
    private SearchEndpoint sourceEndpoint;

    @Nullable
    private SearchEndpoint destinationEndpoint;

    @NonNull
    public String getSourceText() {
        return sourceText;
    }

    @NonNull
    public String getDestinationText() {
        return destinationText;
    }

    @Nullable
    public SearchEndpoint getSourceEndpoint() {
        return sourceEndpoint;
    }

    @Nullable
    public SearchEndpoint getDestinationEndpoint() {
        return destinationEndpoint;
    }

    public void editSourceText(@Nullable String text) {
        sourceText = safe(text);
        sourceEndpoint = null;
    }

    public void editDestinationText(@Nullable String text) {
        destinationText = safe(text);
        destinationEndpoint = null;
    }

    public void selectSource(@Nullable SearchEndpoint endpoint) {
        sourceEndpoint = endpoint != null && endpoint.isValid() ? endpoint : null;
        sourceText = sourceEndpoint != null ? sourceEndpoint.label : "";
    }

    public void selectDestination(@Nullable SearchEndpoint endpoint) {
        destinationEndpoint = endpoint != null && endpoint.isValid() ? endpoint : null;
        destinationText = destinationEndpoint != null ? destinationEndpoint.label : "";
    }

    public void clearSource() {
        sourceText = "";
        sourceEndpoint = null;
    }

    public void clearDestination() {
        destinationText = "";
        destinationEndpoint = null;
    }

    /** Exchanges both the displayed text and the actual selected endpoint objects. */
    public void swap() {
        String oldText = sourceText;
        sourceText = destinationText;
        destinationText = oldText;
        SearchEndpoint oldEndpoint = sourceEndpoint;
        sourceEndpoint = destinationEndpoint;
        destinationEndpoint = oldEndpoint;
    }

    public void restore(@NonNull SearchEndpoint source, @NonNull SearchEndpoint destination) {
        selectSource(source);
        selectDestination(destination);
    }

    public void restoreSavedState(
            @Nullable String sourceText,
            @Nullable String destinationText,
            @Nullable SearchEndpoint sourceEndpoint,
            @Nullable SearchEndpoint destinationEndpoint) {
        this.sourceText = safe(sourceText);
        this.destinationText = safe(destinationText);
        this.sourceEndpoint = sourceEndpoint != null && sourceEndpoint.isValid()
                ? sourceEndpoint : null;
        this.destinationEndpoint = destinationEndpoint != null && destinationEndpoint.isValid()
                ? destinationEndpoint : null;
        if (this.sourceEndpoint != null) {
            this.sourceText = this.sourceEndpoint.label;
        }
        if (this.destinationEndpoint != null) {
            this.destinationText = this.destinationEndpoint.label;
        }
    }

    @NonNull
    public ValidationResult validate() {
        return validate(0, 0);
    }

    /**
     * Validates the form. {@code sourceMatchCount}/{@code destinationMatchCount} are the number
     * of local candidates matching the typed text, used to distinguish an ambiguous typed name
     * from an unresolved one.
     */
    @NonNull
    public ValidationResult validate(int sourceMatchCount, int destinationMatchCount) {
        String sourceTrimmed = sourceText.trim();
        String destinationTrimmed = destinationText.trim();
        if (sourceTrimmed.isEmpty() && destinationTrimmed.isEmpty()) {
            return new ValidationResult(ValidationCode.BOTH_BLANK, Field.BOTH);
        }
        if (sourceTrimmed.isEmpty()) {
            return new ValidationResult(ValidationCode.SOURCE_BLANK, Field.SOURCE);
        }
        if (destinationTrimmed.isEmpty()) {
            return new ValidationResult(ValidationCode.DEST_BLANK, Field.DEST);
        }
        if (sourceEndpoint == null || !sourceEndpoint.isValid()
                || !sourceTrimmed.equalsIgnoreCase(sourceEndpoint.label)) {
            if (sourceEndpoint == null && sourceMatchCount > 1) {
                return new ValidationResult(ValidationCode.SOURCE_AMBIGUOUS, Field.SOURCE);
            }
            return new ValidationResult(ValidationCode.SOURCE_UNRESOLVED, Field.SOURCE);
        }
        if (destinationEndpoint == null || !destinationEndpoint.isValid()
                || !destinationTrimmed.equalsIgnoreCase(destinationEndpoint.label)) {
            if (destinationEndpoint == null && destinationMatchCount > 1) {
                return new ValidationResult(
                        ValidationCode.DEST_AMBIGUOUS, Field.DEST);
            }
            return new ValidationResult(ValidationCode.DEST_UNRESOLVED, Field.DEST);
        }
        if (sourceEndpoint.samePlaceAs(destinationEndpoint)) {
            return new ValidationResult(ValidationCode.SAME_ENDPOINT, Field.NONE);
        }
        return new ValidationResult(ValidationCode.OK, Field.NONE);
    }

    @NonNull
    private static String safe(@Nullable String value) {
        return value == null ? "" : value;
    }
}
