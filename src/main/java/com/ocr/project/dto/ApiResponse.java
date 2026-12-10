package com.ocr.project.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Standard project success envelope paired with RFC 9457 ProblemDetail error responses.
 */
@Schema(description = "Standard success envelope. Errors use RFC 9457 Problem Details instead.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        @Schema(description = "Always true for successful responses.", example = "true")
        boolean success,

        @Schema(description = "Operation result payload.")
        T data,

        @Schema(description = "Server time when the response was created.", example = "2026-01-01T00:00:00Z")
        Instant timestamp
) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, Instant.now());
    }
}
