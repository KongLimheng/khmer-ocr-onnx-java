package com.ocr.project.service;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import com.ocr.project.engine.OnnxTextDetector;
import com.ocr.project.engine.OnnxTextRecognizer;

/**
 * Readiness health indicator verifying both ONNX OCR sessions are loaded.
 */
@Component("ocrModels")
public class OcrModelsHealthIndicator implements HealthIndicator {

    private final OnnxTextDetector detector;
    private final OnnxTextRecognizer recognizer;

    public OcrModelsHealthIndicator(OnnxTextDetector detector, OnnxTextRecognizer recognizer) {
        this.detector = detector;
        this.recognizer = recognizer;
    }

    @Override
    public Health health() {
        boolean detReady = detector.isLoaded();
        boolean recReady = recognizer.isLoaded();
        if (detReady && recReady) {
            return Health.up()
                    .withDetail("detector", "loaded")
                    .withDetail("recognizer", "loaded")
                    .withDetail("charsetSize", recognizer.charsetSize())
                    .build();
        }
        return Health.down()
                .withDetail("detector", detReady ? "loaded" : "missing")
                .withDetail("recognizer", recReady ? "loaded" : "missing")
                .build();
    }
}
