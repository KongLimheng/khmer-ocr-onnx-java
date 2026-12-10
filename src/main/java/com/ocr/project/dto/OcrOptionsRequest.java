package com.ocr.project.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;

/**
 * Optional per-request OCR parameter overrides bound from query or form parameters.
 */
@Schema(description = "Optional OCR parameter overrides. Omitted fields fall back to the configured defaults.")
public record OcrOptionsRequest(
        @Schema(description = "Detector probability threshold. Defaults to `ocr.detector.thresh`.")
        @Nullable @DecimalMin("0.01") @DecimalMax("0.99") Double thresh,

        @Schema(description = "Detector box threshold. Defaults to `ocr.detector.box-thresh`.")
        @Nullable @DecimalMin("0.01") @DecimalMax("0.99") Double boxThresh,

        @Schema(description = "Polygon unclip ratio applied by the DB post-processor. Defaults to `ocr.detector.unclip-ratio`.")
        @Nullable @DecimalMin("1.0") @DecimalMax("5.0") Double unclipRatio,

        @Schema(description = "Minimum recognition confidence for a line to be kept by `extract`. Defaults to `ocr.recognizer.min-rec-score`.")
        @Nullable @DecimalMin("0.0") @DecimalMax("1.0") Double minRecScore,

        @Schema(description = "Long-side resize limit used before detection (64-4096). Defaults to `ocr.detector.limit-side-len`.")
        @Nullable @Min(64) @Max(4096) Integer limitSideLen,

        @Schema(description = "Minimum side length used by the detector resize (64-4096, must be <= `limitSideLen`). Defaults to `ocr.detector.min-side-len`.")
        @Nullable @Min(64) @Max(4096) Integer minSideLen,

        @Schema(description = "Try 90 and 270 degree rotations for vertical lines. Defaults to `ocr.recognizer.try-vertical`.")
        @Nullable Boolean tryVertical,

        @Schema(description = "Try a 180 degree rotation for upside-down lines. Defaults to `ocr.recognizer.try-180`.")
        @Nullable Boolean try180,

        @Schema(description = "Include paragraph blocks in the `extract` response. Defaults to `true`.")
        @Nullable Boolean includeBlocks,

        @Schema(description = "Include individual lines in the `extract` response. Defaults to `true`.")
        @Nullable Boolean includeLines
) {
    public boolean resolveIncludeBlocks() {
        return includeBlocks == null || includeBlocks;
    }

    public boolean resolveIncludeLines() {
        return includeLines == null || includeLines;
    }
}
