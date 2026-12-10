package com.ocr.project.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Full OCR response containing recognized text, layout blocks, lines, image
 * dimensions, and timings.
 */
@Schema(description = "OCR extraction result with recognized text, optional layout details, and stage timings.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OcrResponse(
                @Schema(description = "Recognized text in reading order; blocks are separated by blank lines.", example = "សួស្តី") String text,

                @Schema(description = "Paragraph blocks, or null when `includeBlocks` is false.") @Nullable List<OcrBlockResponse> blocks,

                @Schema(description = "Individual lines, or null when `includeLines` is false.") @Nullable List<OcrLineResponse> lines,

                @Schema(description = "Source image width in pixels.", example = "900") int width,

                @Schema(description = "Source image height in pixels.", example = "320") int height,

                @Schema(description = "Stage timings in milliseconds.") OcrTimingResponse timing) {
        @Schema(description = "Paragraph block containing one or more recognized lines.")
        public record OcrBlockResponse(
                        @Schema(description = "Axis-aligned block bounding box, as four [x, y] points.") List<List<Integer>> box,

                        @Schema(description = "Detected line polygons belonging to the block.") List<List<List<Integer>>> boxes,

                        @Schema(description = "Block text with lines separated by newlines.") String text,

                        @Schema(description = "Length-weighted recognition confidence (0.0-1.0).", example = "0.94") double recScore,

                        @Schema(description = "Mean detection confidence (0.0-1.0).", example = "0.91") double detScore,

                        @Schema(description = "Indices of the block's lines in the top-level `lines` array.") List<Integer> lines) {
        }

        @Schema(description = "Recognized text line with its geometry and confidence scores.")
        public record OcrLineResponse(
                        @Schema(description = "Recognized line text.") String text,

                        @Schema(description = "Axis-aligned line bounding box, as four [x, y] points.") List<List<Integer>> box,

                        @Schema(description = "Detected polygon quads for the line, before long-line stitching.") List<List<List<Integer>>> quads,

                        @Schema(description = "Recognized text of each stitched window, in reading order.") List<String> parts,

                        @Schema(description = "Recognition confidence (0.0-1.0).", example = "0.94") double recScore,

                        @Schema(description = "Detection confidence (0.0-1.0).", example = "0.91") double detScore,

                        @Schema(description = "Index of the block containing this line.") int block) {
        }

        @Schema(description = "Pipeline stage timings in milliseconds.")
        public record OcrTimingResponse(
                        @Schema(description = "Text detection time in milliseconds.", example = "120") long detectionMs,

                        @Schema(description = "Recognition time in milliseconds.", example = "340") long recognitionMs,

                        @Schema(description = "Total request processing time in milliseconds.", example = "470") long totalMs) {
        }
}
