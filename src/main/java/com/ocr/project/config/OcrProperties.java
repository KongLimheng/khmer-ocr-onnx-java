package com.ocr.project.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.file.Path;

/**
 * Validated configuration properties for the Khmer ONNX OCR engine and API limits.
 */
@Validated
@ConfigurationProperties("ocr")
public record OcrProperties(
        @Valid @NotNull ModelProperties models,
        @Valid @NotNull DetectorProperties detector,
        @Valid @NotNull RecognizerProperties recognizer,
        @Valid @NotNull LimitProperties limits
) {

    public record ModelProperties(
            @NotNull Path detectorPath,
            @NotNull Path recognizerPath,
            @NotBlank String dictResource,
            @Min(0) int intraOpThreads,
            @Min(0) int interOpThreads
    ) {
    }

    public record DetectorProperties(
            @Min(64) @Max(4096) int limitSideLen,
            @Min(64) @Max(4096) int minSideLen,
            @DecimalMin("0.01") @DecimalMax("0.99") double thresh,
            @DecimalMin("0.01") @DecimalMax("0.99") double boxThresh,
            @DecimalMin("1.0") @DecimalMax("5.0") double unclipRatio,
            @Min(1) @Max(5000) int maxCandidates,
            @NotBlank String scoreMode,
            boolean dilate
    ) {
        public DetectorProperties {
            if (minSideLen > limitSideLen) {
                throw new IllegalArgumentException(
                        "ocr.detector.min-side-len (%d) must be <= ocr.detector.limit-side-len (%d)"
                                .formatted(minSideLen, limitSideLen));
            }
            if (!"slow".equals(scoreMode) && !"fast".equals(scoreMode)) {
                throw new IllegalArgumentException(
                        "ocr.detector.score-mode must be 'slow' or 'fast', got: " + scoreMode);
            }
        }
    }

    public record RecognizerProperties(
            @Min(16) @Max(128) int baseHeight,
            @Min(1) @Max(64) int maxRatio,
            @DecimalMin("0.0") @DecimalMax("1.0") double cropPadX,
            @DecimalMin("0.0") @DecimalMax("1.0") double cropPadY,
            @DecimalMin("0.0") @DecimalMax("1.0") double minRecScore,
            @Min(1) @Max(256) int batchSize,
            boolean tryVertical,
            boolean try180,
            boolean normalizeOutput
    ) {
    }

    public record LimitProperties(
            @Min(1024) long maxImageBytes,
            @Min(1024) long maxImagePixels,
            @Min(64) int maxSidePixels
    ) {
    }
}
