package com.ochoa.ticketflow_backend.exception;

import java.time.Instant;
import java.util.Map;

public record ApiError(
    int status,
    String error,
    String message,
    Instant timestamp,
    Map<String, String> fieldErrors
) {
}
