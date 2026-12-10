package com.ocr.project.controller;

import java.io.IOException;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.ocr.project.dto.ApiResponse;
import com.ocr.project.dto.OcrDetectResponse;
import com.ocr.project.dto.OcrModelInfoResponse;
import com.ocr.project.dto.OcrOptionsRequest;
import com.ocr.project.dto.OcrResponse;
import com.ocr.project.exception.InvalidImageException;
import com.ocr.project.service.OcrService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * REST adapter exposing Khmer OCR extraction, text detection, and model
 * diagnostics.
 */
@RestController
@RequestMapping("/api/{version}/ocr")
@Tag(name = "OCR", description = "Khmer and Latin OCR extraction, text detection, and model diagnostics")
public class OcrController {

    private final OcrService ocrService;

    public OcrController(OcrService ocrService) {
        this.ocrService = ocrService;
    }

    @Operation(operationId = "extractText", summary = "Extract recognized text from an image", description = """
            Runs the full OCR pipeline: text detection, line cropping and long-line stitching, \
            ONNX recognition, Khmer canonical normalization, and reading-order layout analysis.

            The response always contains the recognized text, image dimensions, and stage timings. \
            Set `includeBlocks` or `includeLines` to `false` to omit the layout details.
            """)
    @OcrUploadResponses
    @PostMapping(value = "/extract", version = "1.0+", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiResponse<OcrResponse>> extract(
            @Parameter(description = "Image to process: JPEG, PNG, WEBP, BMP, or TIFF", required = true) @RequestPart("image") MultipartFile image,
            @Valid @ParameterObject @ModelAttribute OcrOptionsRequest options) {
        byte[] bytes = readImageBytes(image);
        return ResponseEntity.ok(ApiResponse.ok(ocrService.extract(bytes, options)));
    }

    @Operation(operationId = "detectText", summary = "Detect text line polygons", description = """
            Runs text detection only and returns each detected line as a four-point polygon \
            plus its detection confidence. Recognition is not performed.
            """)
    @OcrUploadResponses
    @PostMapping(value = "/detect", version = "1.0+", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiResponse<OcrDetectResponse>> detect(
            @Parameter(description = "Image to process: JPEG, PNG, WEBP, BMP, or TIFF", required = true) @RequestPart("image") MultipartFile image,
            @Valid @ParameterObject @ModelAttribute OcrOptionsRequest options) {
        byte[] bytes = readImageBytes(image);
        return ResponseEntity.ok(ApiResponse.ok(ocrService.detect(bytes, options)));
    }

    @Operation(operationId = "getModelInfo", summary = "Get loaded ONNX model information", description = """
            Reports the detector and recognizer paths, load status, model metadata, \
            input/output shapes, and the recognizer charset size.
            """)
    @GetMapping(value = "/models", version = "1.0+", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiResponse<OcrModelInfoResponse>> models() {
        return ResponseEntity.ok(ApiResponse.ok(ocrService.modelInfo()));
    }

    private static byte[] readImageBytes(MultipartFile image) {
        if (image.isEmpty()) {
            throw InvalidImageException.badRequest("EMPTY_IMAGE", "Uploaded image file is empty");
        }
        try {
            return image.getBytes();
        } catch (IOException ex) {
            throw InvalidImageException.badRequest("CORRUPT_IMAGE", "Failed to read uploaded image stream");
        }
    }
}
