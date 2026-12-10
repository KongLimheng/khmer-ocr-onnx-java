package com.ocr.project.engine;

import com.ocr.project.config.OcrProperties;
import com.ocr.project.exception.InvalidImageException;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;
import org.springframework.stereotype.Component;

/**
 * Validates and decodes uploaded image bytes into an RGB {@link Mat}.
 * Restricts decoding to allowlisted formats (JPEG, PNG, WEBP, BMP, TIFF) and enforces pixel limits.
 */
@Component
public class ImageLoader {

    private final OcrProperties.LimitProperties limits;

    public ImageLoader(OcrProperties properties) {
        this.limits = properties.limits();
    }

    /**
     * Decodes validated image bytes into an RGB {@code CV_8UC3} {@link Mat}.
     * Caller owns the returned {@link Mat} and must call {@link Mat#release()}.
     */
    public Mat loadRgb(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw InvalidImageException.badRequest("EMPTY_IMAGE", "Uploaded image file is empty");
        }
        if (bytes.length > limits.maxImageBytes()) {
            throw InvalidImageException.payloadTooLarge(
                    "Uploaded image exceeds maximum allowed bytes (%d)".formatted(limits.maxImageBytes()));
        }
        if (!isAllowlistedFormat(bytes)) {
            throw InvalidImageException.unsupportedMediaType(
                    "Unsupported image format; allowed formats: JPEG, PNG, WEBP, BMP, TIFF");
        }

        MatOfByte buffer = new MatOfByte(bytes);
        Mat bgr = null;
        Mat rgb = new Mat();
        try {
            bgr = Imgcodecs.imdecode(buffer, Imgcodecs.IMREAD_COLOR);
            if (bgr == null || bgr.empty() || bgr.cols() <= 0 || bgr.rows() <= 0) {
                throw InvalidImageException.badRequest("CORRUPT_IMAGE", "Image could not be decoded");
            }
            long pixels = (long) bgr.rows() * bgr.cols();
            if (pixels > limits.maxImagePixels()) {
                throw InvalidImageException.badRequest(
                        "IMAGE_DIMENSIONS_TOO_LARGE",
                        "Image pixel count (%d) exceeds limit (%d)".formatted(pixels, limits.maxImagePixels()));
            }
            int maxDim = Math.max(bgr.cols(), bgr.rows());
            if (maxDim > limits.maxSidePixels()) {
                double scale = (double) limits.maxSidePixels() / maxDim;
                int targetW = Math.max(1, (int) Math.round(bgr.cols() * scale));
                int targetH = Math.max(1, (int) Math.round(bgr.rows() * scale));
                Mat resized = new Mat();
                try {
                    Imgproc.resize(bgr, resized, new Size(targetW, targetH), 0, 0, Imgproc.INTER_AREA);
                    Imgproc.cvtColor(resized, rgb, Imgproc.COLOR_BGR2RGB);
                } finally {
                    resized.release();
                }
            } else {
                Imgproc.cvtColor(bgr, rgb, Imgproc.COLOR_BGR2RGB);
            }
            return rgb;
        } catch (RuntimeException ex) {
            rgb.release();
            if (ex instanceof InvalidImageException) {
                throw ex;
            }
            throw InvalidImageException.badRequest("CORRUPT_IMAGE", "Image could not be decoded");
        } finally {
            buffer.release();
            if (bgr != null) {
                bgr.release();
            }
        }
    }

    static boolean isAllowlistedFormat(byte[] b) {
        if (b.length < 4) {
            return false;
        }
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return true;
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (b.length >= 8
                && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && (b[4] & 0xFF) == 0x0D && (b[5] & 0xFF) == 0x0A && (b[6] & 0xFF) == 0x1A && (b[7] & 0xFF) == 0x0A) {
            return true;
        }
        // WEBP: RIFF....WEBP
        if (b.length >= 12
                && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return true;
        }
        // BMP: BM
        if (b[0] == 'B' && b[1] == 'M') {
            return true;
        }
        // TIFF: II*\0 or MM\0*
        if ((b[0] == 'I' && b[1] == 'I' && (b[2] & 0xFF) == 0x2A && b[3] == 0x00)
                || (b[0] == 'M' && b[1] == 'M' && b[2] == 0x00 && (b[3] & 0xFF) == 0x2A)) {
            return true;
        }
        return false;
    }
}
