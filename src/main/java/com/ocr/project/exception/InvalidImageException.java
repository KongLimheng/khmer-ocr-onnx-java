package com.ocr.project.exception;

import org.springframework.http.HttpStatus;

/**
 * Raised when an uploaded image is missing, empty, oversized, corrupted, or an unsupported format.
 */
public class InvalidImageException extends DomainException {

    public InvalidImageException(String errorCode, HttpStatus status, String message) {
        super(errorCode, status, message);
    }

    public static InvalidImageException badRequest(String errorCode, String message) {
        return new InvalidImageException(errorCode, HttpStatus.BAD_REQUEST, message);
    }

    public static InvalidImageException unsupportedMediaType(String message) {
        return new InvalidImageException("UNSUPPORTED_IMAGE_FORMAT", HttpStatus.UNSUPPORTED_MEDIA_TYPE, message);
    }

    public static InvalidImageException payloadTooLarge(String message) {
        return new InvalidImageException("IMAGE_TOO_LARGE", HttpStatus.CONTENT_TOO_LARGE, message);
    }
}
