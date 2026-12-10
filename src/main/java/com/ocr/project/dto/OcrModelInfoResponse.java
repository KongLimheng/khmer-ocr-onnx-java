package com.ocr.project.dto;

import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Metadata and runtime diagnostics for the loaded ONNX detection and
 * recognition models.
 */
@Schema(description = "Metadata and runtime diagnostics for the loaded ONNX detector and recognizer.")
public record OcrModelInfoResponse(
                @Schema(description = "Detector model details.") ModelDetails detector,

                @Schema(description = "Recognizer model details.") ModelDetails recognizer,

                @Schema(description = "Number of characters in the recognizer vocabulary.", example = "213") int charsetSize) {
        @Schema(description = "Loaded model path, status, metadata, and tensor shapes.")
        public record ModelDetails(
                        @Schema(description = "Configured filesystem path of the ONNX model.") String path,

                        @Schema(description = "Whether the model was loaded successfully.") boolean loaded,

                        @Schema(description = "ONNX model metadata key-value pairs.") Map<String, String> metadata,

                        @Schema(description = "Model input and output tensor descriptions.") ListInfo io) {
        }

        @Schema(description = "Model input and output tensor names mapped to their descriptions.")
        public record ListInfo(
                        @Schema(description = "Input tensor name to shape/type description.") Map<String, String> inputs,

                        @Schema(description = "Output tensor name to shape/type description.") Map<String, String> outputs) {
        }
}
