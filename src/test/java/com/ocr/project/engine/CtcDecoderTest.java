package com.ocr.project.engine;

import com.ocr.project.config.OcrProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.io.IOException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CtcDecoderTest {

    @Test
    void decode_whenDictionaryLoaded_shouldHave213ClassesAndCollapseCtcRepeats() throws IOException {
        OcrProperties props = new OcrProperties(
                new OcrProperties.ModelProperties(Path.of("det.onnx"), Path.of("rec.onnx"),
                        "classpath:ocr/khmer_dict_v3.txt", 0, 0),
                new OcrProperties.DetectorProperties(1280, 736, 0.3, 0.5, 1.5, 1000, "slow", false),
                new OcrProperties.RecognizerProperties(48, 20, 0.1, 0.16, 0.5, 32, true, false, true),
                new OcrProperties.LimitProperties(10_000_000L, 16_000_000L, 12_000));
        CtcDecoder decoder = new CtcDecoder(props, new DefaultResourceLoader());

        assertThat(decoder.charsetSize()).isEqualTo(213);

        // Class 1 is 'ក' (U+1780), class 0 is blank
        float[][] probs = new float[5][213];
        probs[0][1] = 0.9f; // ក
        probs[1][1] = 0.8f; // repeat ក -> collapsed
        probs[2][0] = 0.99f; // blank
        probs[3][1] = 0.95f; // ក again after blank
        probs[4][212] = 0.85f; // space

        CtcDecoder.DecodedLine decoded = decoder.decode(probs);
        assertThat(decoded.text()).isEqualTo("កក ");
        assertThat(decoded.score()).isCloseTo((0.9 + 0.95 + 0.85) / 3.0, org.assertj.core.data.Offset.offset(1e-5));
        assertThat(decoded.positions()).hasSize(3);
    }
}
