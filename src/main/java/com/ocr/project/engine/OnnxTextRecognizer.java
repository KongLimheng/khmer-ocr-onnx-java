package com.ocr.project.engine;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxModelMetadata;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import com.ocr.project.config.OcrProperties;
import com.ocr.project.dto.OcrModelInfoResponse;
import com.ocr.project.exception.OcrProcessingException;
import jakarta.annotation.PreDestroy;
import org.opencv.core.Mat;
import org.springframework.stereotype.Component;

import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ONNX Runtime SVTRv2 text-line recognizer using {@code khmer_rec_svtrv2_latest.onnx}.
 */
@Component
public class OnnxTextRecognizer {

    private final OcrProperties.RecognizerProperties defaults;
    private final Path modelPath;
    private final OrtEnvironment env;
    private final OrtSession session;
    private final String inputName;
    private final RatioImageResizer resizer;
    private final CtcDecoder decoder;

    public OnnxTextRecognizer(
            OcrProperties properties,
            OrtEnvironment env,
            RatioImageResizer resizer,
            CtcDecoder decoder) throws OrtException {
        this.defaults = properties.recognizer();
        this.modelPath = properties.models().recognizerPath();
        if (!Files.isRegularFile(modelPath)) {
            throw new IllegalStateException("Recognizer ONNX model file not found: " + modelPath);
        }
        this.env = env;
        this.resizer = resizer;
        this.decoder = decoder;
        try (OrtSession.SessionOptions opts = new OrtSession.SessionOptions()) {
            if (properties.models().intraOpThreads() > 0) {
                opts.setIntraOpNumThreads(properties.models().intraOpThreads());
            }
            if (properties.models().interOpThreads() > 0) {
                opts.setInterOpNumThreads(properties.models().interOpThreads());
            }
            this.session = env.createSession(modelPath.toString(), opts);
        }
        this.inputName = session.getInputNames().iterator().next();

        String expectedClasses = session.getMetadata().getCustomMetadata().get("anaksor_classes");
        if (expectedClasses != null && Integer.parseInt(expectedClasses) != decoder.charsetSize()) {
            throw new IllegalStateException(
                    "Recognizer expects %s classes, but charset has %d"
                            .formatted(expectedClasses, decoder.charsetSize()));
        }
    }

    /**
     * Recognizes a list of RGB line crops, bucketing by target shape to batch without padding.
     */
    public List<CtcDecoder.DecodedLine> recognizeBatch(List<Mat> rgbCrops) {
        if (rgbCrops.isEmpty()) {
            return List.of();
        }
        CtcDecoder.DecodedLine[] results = new CtcDecoder.DecodedLine[rgbCrops.size()];
        Map<RatioImageResizer.TargetShape, List<Integer>> buckets = new LinkedHashMap<>();
        for (int i = 0; i < rgbCrops.size(); i++) {
            Mat crop = rgbCrops.get(i);
            RatioImageResizer.TargetShape shape = resizer.shapeFor(crop.cols(), crop.rows());
            buckets.computeIfAbsent(shape, ignored -> new ArrayList<>()).add(i);
        }

        int baseBatch = defaults.batchSize();
        for (Map.Entry<RatioImageResizer.TargetShape, List<Integer>> entry : buckets.entrySet()) {
            RatioImageResizer.TargetShape target = entry.getKey();
            List<Integer> indices = entry.getValue();
            double ratio = (double) target.width() / target.height();
            int chunkCap = ratio <= 4.0
                    ? baseBatch
                    : Math.max(1, (int) (baseBatch * 16.0 / (ratio * ratio)));

            for (int start = 0; start < indices.size(); start += chunkCap) {
                int end = Math.min(indices.size(), start + chunkCap);
                List<Integer> chunk = indices.subList(start, end);
                runChunk(rgbCrops, chunk, target, results);
            }
        }
        return Arrays.asList(results);
    }

    private void runChunk(
            List<Mat> rgbCrops,
            List<Integer> chunk,
            RatioImageResizer.TargetShape target,
            CtcDecoder.DecodedLine[] results) {
        int b = chunk.size();
        int singleSize = 3 * target.height() * target.width();
        float[] batchTensor = new float[b * singleSize];
        for (int i = 0; i < b; i++) {
            float[] chw = resizer.toChwNormalized(rgbCrops.get(chunk.get(i)), target);
            System.arraycopy(chw, 0, batchTensor, i * singleSize, singleSize);
        }

        long[] shape = {b, 3L, target.height(), target.width()};
        try (OnnxTensor inputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(batchTensor), shape);
             OrtSession.Result result = session.run(Map.of(inputName, inputTensor))) {
            float[][][] probs = (float[][][]) result.get(0).getValue();
            for (int i = 0; i < b; i++) {
                results[chunk.get(i)] = decoder.decode(probs[i]);
            }
        } catch (OrtException ex) {
            throw new OcrProcessingException("Recognizer ONNX inference failed", ex);
        }
    }

    public boolean isLoaded() {
        return session != null;
    }

    public int charsetSize() {
        return decoder.charsetSize();
    }

    public OcrModelInfoResponse.ModelDetails modelDetails() {
        try {
            OnnxModelMetadata meta = session.getMetadata();
            Map<String, String> inputs = new LinkedHashMap<>();
            for (Map.Entry<String, NodeInfo> e : session.getInputInfo().entrySet()) {
                inputs.put(e.getKey(), e.getValue().getInfo().toString());
            }
            Map<String, String> outputs = new LinkedHashMap<>();
            for (Map.Entry<String, NodeInfo> e : session.getOutputInfo().entrySet()) {
                outputs.put(e.getKey(), e.getValue().getInfo().toString());
            }
            return new OcrModelInfoResponse.ModelDetails(
                    modelPath.toString(),
                    true,
                    new LinkedHashMap<>(meta.getCustomMetadata()),
                    new OcrModelInfoResponse.ListInfo(inputs, outputs));
        } catch (OrtException ex) {
            throw new OcrProcessingException("Failed to read recognizer ONNX metadata", ex);
        }
    }

    @PreDestroy
    public void close() {
        try {
            session.close();
        } catch (OrtException ignored) {
        }
    }
}
