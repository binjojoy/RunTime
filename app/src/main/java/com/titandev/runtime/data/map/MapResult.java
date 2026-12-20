package com.titandev.runtime.data.map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Typed result wrapper for dynamic map provider operations.
 */
public final class MapResult<T> {

    public enum Status {
        SUCCESS,
        NETWORK_OFFLINE,
        RATE_LIMITED,
        SERVER_ERROR,
        NO_ROUTE,
        INVALID_INPUT,
        TIMEOUT,
        INVALID_RESPONSE,
        HTTP_NOT_ACCEPTABLE
    }

    @NonNull
    public final Status status;

    @Nullable
    public final T data;

    @Nullable
    public final String errorMessage;

    public final int httpStatusCode;
    public final int retryAfterSeconds;

    private MapResult(@NonNull Status status, @Nullable T data, @Nullable String errorMessage, int httpStatusCode) {
        this.status = status;
        this.data = data;
        this.errorMessage = errorMessage;
        this.httpStatusCode = httpStatusCode;
        this.retryAfterSeconds = 0;
    }

    private MapResult(@NonNull Status status, @Nullable T data, @Nullable String errorMessage,
                      int httpStatusCode, int retryAfterSeconds) {
        this.status = status;
        this.data = data;
        this.errorMessage = errorMessage;
        this.httpStatusCode = httpStatusCode;
        this.retryAfterSeconds = Math.max(0, retryAfterSeconds);
    }

    public static <T> MapResult<T> success(@NonNull T data) {
        return new MapResult<>(Status.SUCCESS, data, null, 200);
    }

    public static <T> MapResult<T> error(@NonNull Status status, @Nullable String errorMessage) {
        return new MapResult<>(status, null, errorMessage, 0);
    }

    public static <T> MapResult<T> error(@NonNull Status status, int httpStatusCode, @Nullable String errorMessage) {
        return new MapResult<>(status, null, errorMessage, httpStatusCode);
    }

    public static <T> MapResult<T> error(@NonNull Status status, int httpStatusCode,
                                         @Nullable String errorMessage, int retryAfterSeconds) {
        return new MapResult<>(status, null, errorMessage, httpStatusCode, retryAfterSeconds);
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS && data != null;
    }
}
