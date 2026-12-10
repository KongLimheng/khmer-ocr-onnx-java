package com.ocr.project.engine;

import com.ocr.project.config.OcrProperties;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.springframework.stereotype.Component;

/**
 * Aspect-ratio bucket resizer matching {@code anaksor.recognizer._RatioResize}.
 */
@Component
public class RatioImageResizer {

    public record TargetShape(int width, int height) {
    }

    private static final int[][] BASE_SHAPES = {
            {64, 64},
            {96, 48},
            {144, 48},
            {192, 48}
    };

    private final int baseHeight;
    private final int maxRatio;

    public RatioImageResizer(OcrProperties properties) {
        this.baseHeight = properties.recognizer().baseHeight();
        this.maxRatio = properties.recognizer().maxRatio();
    }

    public int maxRatio() {
        return maxRatio;
    }

    public TargetShape shapeFor(int width, int height) {
        int ratio = Math.min(Math.max(1, (int) Math.rint((double) width / Math.max(height, 1))), maxRatio);
        if (ratio <= BASE_SHAPES.length) {
            int[] s = BASE_SHAPES[ratio - 1];
            if (baseHeight == 48) {
                return new TargetShape(s[0], s[1]);
            }
        }
        return new TargetShape(baseHeight * ratio, baseHeight);
    }

    /**
     * Resizes an RGB {@code CV_8UC3} crop to {@code target} using bicubic interpolation
     * and normalizes pixels to {@code [-1, 1]} in CHW RGB layout.
     */
    public float[] toChwNormalized(Mat rgbCrop, TargetShape target) {
        OpenCvLoader.ensureLoaded();
        Mat resized = new Mat();
        try {
            Imgproc.resize(rgbCrop, resized, new Size(target.width(), target.height()), 0, 0, Imgproc.INTER_CUBIC);
            int plane = target.width() * target.height();
            byte[] rgbBytes = new byte[plane * 3];
            resized.get(0, 0, rgbBytes);

            float[] chw = new float[3 * plane];
            for (int i = 0; i < plane; i++) {
                int base = i * 3;
                float r = ((rgbBytes[base] & 0xFF) / 255.0f - 0.5f) / 0.5f;
                float g = ((rgbBytes[base + 1] & 0xFF) / 255.0f - 0.5f) / 0.5f;
                float b = ((rgbBytes[base + 2] & 0xFF) / 255.0f - 0.5f) / 0.5f;
                chw[i] = r;
                chw[plane + i] = g;
                chw[2 * plane + i] = b;
            }
            return chw;
        } finally {
            resized.release();
        }
    }
}
