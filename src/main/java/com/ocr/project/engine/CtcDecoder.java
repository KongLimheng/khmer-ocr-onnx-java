package com.ocr.project.engine;

import com.ocr.project.config.OcrProperties;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * CTC greedy and position-aware decoder backed by {@code khmer_dict_v3.txt}.
 */
@Component
public class CtcDecoder {

    public record CharPosition(String ch, double xFrac, double prob) {
    }

    public record DecodedLine(String text, double score, List<CharPosition> positions) {
    }

    private final List<String> classes;

    public CtcDecoder(OcrProperties properties, ResourceLoader resourceLoader) throws IOException {
        Resource resource = resourceLoader.getResource(properties.models().dictResource());
        List<String> loaded = new ArrayList<>();
        loaded.add("blank"); // index 0 = CTC blank
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                loaded.add(line);
            }
        }
        loaded.add(" "); // use_space_char: true
        this.classes = Collections.unmodifiableList(loaded);
    }

    public int charsetSize() {
        return classes.size();
    }

    /**
     * Decodes a single {@code (T, C)} CTC probability matrix into text, mean confidence,
     * and horizontal cluster positions.
     */
    public DecodedLine decode(float[][] probs) {
        int steps = probs.length;
        if (steps == 0) {
            return new DecodedLine("", 0.0, List.of());
        }

        int[] ids = new int[steps];
        float[] best = new float[steps];
        for (int t = 0; t < steps; t++) {
            float[] row = probs[t];
            int bestIdx = 0;
            float bestVal = row[0];
            for (int c = 1; c < row.length; c++) {
                if (row[c] > bestVal) {
                    bestVal = row[c];
                    bestIdx = c;
                }
            }
            ids[t] = bestIdx;
            best[t] = bestVal;
        }

        // Greedy CTC: drop blank (0) and consecutive duplicates
        StringBuilder textBuilder = new StringBuilder();
        double scoreSum = 0.0;
        int keptCount = 0;
        for (int t = 0; t < steps; t++) {
            int id = ids[t];
            if (id != 0 && (t == 0 || id != ids[t - 1]) && id < classes.size()) {
                textBuilder.append(classes.get(id));
                scoreSum += best[t];
                keptCount++;
            }
        }
        double score = keptCount > 0 ? scoreSum / keptCount : 0.0;

        // Per-run character positions for long-line stitching
        List<CharPosition> positions = new ArrayList<>();
        int t = 0;
        while (t < steps) {
            int e = t;
            float maxRunProb = best[t];
            while (e + 1 < steps && ids[e + 1] == ids[t]) {
                e++;
                if (best[e] > maxRunProb) {
                    maxRunProb = best[e];
                }
            }
            if (ids[t] != 0 && ids[t] < classes.size()) {
                double xFrac = (t + e + 1) / 2.0 / steps;
                positions.add(new CharPosition(classes.get(ids[t]), xFrac, maxRunProb));
            }
            t = e + 1;
        }

        return new DecodedLine(textBuilder.toString(), score, positions);
    }
}
