package com.ocr.project.exception;

import org.springframework.http.HttpStatus;

/**
 * Raised when ONNX inference or image processing fails unexpectedly.
 */
public class OcrProcessingException extends DomainException {

    public OcrProcessingException(String message, Throwable cause) {
        super("OCR_PROCESSING_FAILED", HttpStatus.INTERNAL_SERVER_ERROR, message, cause);
    }

    public OcrProcessingException(String message) {
        super("OCR_PROCESSING_FAILED", HttpStatus.INTERNAL_SERVER_ERROR, message);
    }
}
