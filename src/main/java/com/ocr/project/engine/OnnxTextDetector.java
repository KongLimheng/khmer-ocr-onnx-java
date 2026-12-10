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
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.springframework.stereotype.Component;

import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ONNX Runtime DBNet++ text detector using {@code khmer_det_repvit_dbpp_latest.onnx}.
 */
@Component
public class OnnxTextDetector {

    private static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    private static final float[] STD = {0.229f, 0.224f, 0.225f};

    private final OcrProperties.DetectorProperties defaults;
    private final Path modelPath;
    private final OrtEnvironment env;
    private final OrtSession session;
    private final String inputName;

    public OnnxTextDetector(OcrProperties properties, OrtEnvironment env) throws OrtException {
        this.defaults = properties.detector();
        this.modelPath = properties.models().detectorPath();
        if (!Files.isRegularFile(modelPath)) {
            throw new IllegalStateException("Detector ONNX model file not found: " + modelPath);
        }
        this.env = env;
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
    }

    public DbPostProcessor.DetectionResult detect(
            Mat rgbImg,
            double thresh,
            double boxThresh,
            double unclipRatio,
            int limitSideLen,
            int minSideLen) {
        OpenCvLoader.ensureLoaded();
        int srcH = rgbImg.rows();
        int srcW = rgbImg.cols();
        int longSide = Math.max(srcH, srcW);
        double scale = 1.0;
        if (longSide > limitSideLen) {
            scale = (double) limitSideLen / longSide;
        } else if (longSide < minSideLen) {
            scale = (double) minSideLen / longSide;
        }
        int nh = Math.max(32, (int) Math.round(srcH * scale / 32.0) * 32);
        int nw = Math.max(32, (int) Math.round(srcW * scale / 32.0) * 32);

        Mat resized = new Mat();
        try {
            Imgproc.resize(rgbImg, resized, new Size(nw, nh), 0, 0, Imgproc.INTER_LINEAR);
            int plane = nh * nw;
            byte[] rgbBytes = new byte[plane * 3];
            resized.get(0, 0, rgbBytes);

            // Model trained on BGR input normalized by ImageNet mean/std in CHW layout
            float[] chw = new float[3 * plane];
            for (int i = 0; i < plane; i++) {
                int base = i * 3;
                float r = (rgbBytes[base] & 0xFF) / 255.0f;
                float g = (rgbBytes[base + 1] & 0xFF) / 255.0f;
                float b = (rgbBytes[base + 2] & 0xFF) / 255.0f;

                chw[i] = (b - MEAN[0]) / STD[0];
                chw[plane + i] = (g - MEAN[1]) / STD[1];
                chw[2 * plane + i] = (r - MEAN[2]) / STD[2];
            }

            long[] shape = {1L, 3L, nh, nw};
            try (OnnxTensor inputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), shape);
                 OrtSession.Result result = session.run(Map.of(inputName, inputTensor))) {
                float[][][][] probs = (float[][][][]) result.get(0).getValue();
                float[][] prob2d = probs[0][0];
                int outH = prob2d.length;
                int outW = prob2d[0].length;
                Mat probMat = new Mat(outH, outW, CvType.CV_32FC1);
                try {
                    for (int row = 0; row < outH; row++) {
                        probMat.put(row, 0, prob2d[row]);
                    }
                    return DbPostProcessor.boxesFromMap(
                            probMat,
                            srcH,
                            srcW,
                            thresh,
                            boxThresh,
                            unclipRatio,
                            defaults.maxCandidates(),
                            defaults.scoreMode(),
                            defaults.dilate());
                } finally {
                    probMat.release();
                }
            } catch (OrtException ex) {
                throw new OcrProcessingException("Detector ONNX inference failed", ex);
            }
        } finally {
            resized.release();
        }
    }

    public boolean isLoaded() {
        return session != null;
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
            throw new OcrProcessingException("Failed to read detector ONNX metadata", ex);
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
