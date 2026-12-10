package com.ocr.project.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Text detection-only response containing line bounding polygons and confidence scores.
 */
@Schema(description = "Text detection result with line polygons and confidence scores.")
public record OcrDetectResponse(
        @Schema(description = "Detected line polygons, each made of four [x, y] points.")
        List<List<List<Integer>>> boxes,

        @Schema(description = "Detection confidence for each polygon, in the same order as `boxes`.")
        List<Double> scores,

        @Schema(description = "Source image width in pixels.", example = "900")
        int width,

        @Schema(description = "Source image height in pixels.", example = "320")
        int height,

        @Schema(description = "Detection time in milliseconds.", example = "120")
        long detectionMs
) {
}
