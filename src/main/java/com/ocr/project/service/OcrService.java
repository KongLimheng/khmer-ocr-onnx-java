package com.ocr.project.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.springframework.stereotype.Service;

import com.ocr.project.config.OcrProperties;
import com.ocr.project.dto.OcrDetectResponse;
import com.ocr.project.dto.OcrModelInfoResponse;
import com.ocr.project.dto.OcrOptionsRequest;
import com.ocr.project.dto.OcrResponse;
import com.ocr.project.engine.CtcDecoder;
import com.ocr.project.engine.DbPostProcessor;
import com.ocr.project.engine.GeometryUtils;
import com.ocr.project.engine.ImageLoader;
import com.ocr.project.engine.LayoutAnalyzer;
import com.ocr.project.engine.LongLineStitcher;
import com.ocr.project.engine.OnnxTextDetector;
import com.ocr.project.engine.OnnxTextRecognizer;
import com.ocr.project.exception.InvalidImageException;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/**
 * Application service orchestrating Khmer text detection, recognition, and
 * reading-order layout assembly.
 */
@Service
public class OcrService {

    private static final double MIN_BOX_SIDE = 5.0;
    private static final double CONTAINMENT_THRESHOLD = 0.8;
    private static final double ROTATION_PENALTY = 0.05;

    private final OcrProperties properties;
    private final ImageLoader imageLoader;
    private final OnnxTextDetector detector;
    private final OnnxTextRecognizer recognizer;
    private final ObservationRegistry observationRegistry;

    public OcrService(
            OcrProperties properties,
            ImageLoader imageLoader,
            OnnxTextDetector detector,
            OnnxTextRecognizer recognizer,
            ObservationRegistry observationRegistry) {
        this.properties = properties;
        this.imageLoader = imageLoader;
        this.detector = detector;
        this.recognizer = recognizer;
        this.observationRegistry = observationRegistry;
    }

    public OcrResponse extract(byte[] imageBytes, @Nullable OcrOptionsRequest options) {
        Observation observation = Observation.start("ocr.extract", observationRegistry);
        try {
            OcrOptionsRequest opts = options == null
                    ? new OcrOptionsRequest(null, null, null, null, null, null, null, null, null, null)
                    : options;

            double thresh = opts.thresh() != null ? opts.thresh() : properties.detector().thresh();
            double boxThresh = opts.boxThresh() != null ? opts.boxThresh() : properties.detector().boxThresh();
            double unclipRatio = opts.unclipRatio() != null ? opts.unclipRatio() : properties.detector().unclipRatio();
            int limitSideLen = opts.limitSideLen() != null ? opts.limitSideLen() : properties.detector().limitSideLen();
            int minSideLen = opts.minSideLen() != null ? opts.minSideLen() : properties.detector().minSideLen();
            if (minSideLen > limitSideLen) {
                throw InvalidImageException.badRequest(
                        "INVALID_OPTIONS",
                        "minSideLen (%d) must be <= limitSideLen (%d)".formatted(minSideLen, limitSideLen));
            }
            double minRecScore = opts.minRecScore() != null
                    ? opts.minRecScore()
                    : properties.recognizer().minRecScore();
            boolean tryVertical = opts.tryVertical() != null
                    ? opts.tryVertical()
                    : properties.recognizer().tryVertical();
            boolean try180 = opts.try180() != null
                    ? opts.try180()
                    : properties.recognizer().try180();

            long totalStartNs = System.nanoTime();
            Mat rgb = imageLoader.loadRgb(imageBytes);
            try {
                int width = rgb.cols();
                int height = rgb.rows();

                long detStartNs = System.nanoTime();
                DbPostProcessor.DetectionResult det = detector.detect(
                        rgb, thresh, boxThresh, unclipRatio, limitSideLen, minSideLen);
                long detMs = (System.nanoTime() - detStartNs) / 1_000_000L;

                List<float[][]> ordered = new ArrayList<>(det.boxes().size());
                List<Double> orderedScores = new ArrayList<>(det.boxes().size());
                for (int i = 0; i < det.boxes().size(); i++) {
                    float[][] q = GeometryUtils.orderQuad(det.boxes().get(i));
                    double[] wh = GeometryUtils.quadSize(q);
                    if (Math.min(wh[0], wh[1]) >= MIN_BOX_SIDE) {
                        ordered.add(q);
                        orderedScores.add(det.scores().get(i));
                    }
                }

                List<Integer> keptIndices = GeometryUtils.dropContained(ordered, CONTAINMENT_THRESHOLD);
                List<float[][]> quads = new ArrayList<>(keptIndices.size());
                List<Double> detScores = new ArrayList<>(keptIndices.size());
                for (int idx : keptIndices) {
                    quads.add(ordered.get(idx));
                    detScores.add(orderedScores.get(idx));
                }

                long recStartNs = System.nanoTime();
                Map<Integer, RecognizedLineCandidate> recognized = recognizeQuads(rgb, quads, tryVertical, try180);
                long recMs = (System.nanoTime() - recStartNs) / 1_000_000L;

                List<LayoutAnalyzer.RecognizedBox> items = new ArrayList<>();
                for (Map.Entry<Integer, RecognizedLineCandidate> entry : recognized.entrySet()) {
                    int li = entry.getKey();
                    RecognizedLineCandidate cand = entry.getValue();
                    if (!cand.text().isEmpty() && cand.score() >= minRecScore) {
                        items.add(new LayoutAnalyzer.RecognizedBox(
                                quads.get(li), cand.text(), cand.score(), detScores.get(li)));
                    }
                }

                List<List<LayoutAnalyzer.LineGroup>> paragraphs = LayoutAnalyzer.analyze(items);
                long totalMs = (System.nanoTime() - totalStartNs) / 1_000_000L;

                return assembleResponse(
                        paragraphs,
                        width,
                        height,
                        new OcrResponse.OcrTimingResponse(detMs, recMs, totalMs),
                        opts.resolveIncludeBlocks(),
                        opts.resolveIncludeLines());
            } finally {
                rgb.release();
            }
        } catch (RuntimeException ex) {
            observation.error(ex);
            throw ex;
        } finally {
            observation.stop();
        }
    }

    public OcrDetectResponse detect(byte[] imageBytes, @Nullable OcrOptionsRequest options) {
        Observation observation = Observation.start("ocr.detect", observationRegistry);
        try {
            OcrOptionsRequest opts = options == null
                    ? new OcrOptionsRequest(null, null, null, null, null, null, null, null, null, null)
                    : options;

            double thresh = opts.thresh() != null ? opts.thresh() : properties.detector().thresh();
            double boxThresh = opts.boxThresh() != null ? opts.boxThresh() : properties.detector().boxThresh();
            double unclipRatio = opts.unclipRatio() != null ? opts.unclipRatio() : properties.detector().unclipRatio();
            int limitSideLen = opts.limitSideLen() != null ? opts.limitSideLen() : properties.detector().limitSideLen();
            int minSideLen = opts.minSideLen() != null ? opts.minSideLen() : properties.detector().minSideLen();
            if (minSideLen > limitSideLen) {
                throw InvalidImageException.badRequest(
                        "INVALID_OPTIONS",
                        "minSideLen (%d) must be <= limitSideLen (%d)".formatted(minSideLen, limitSideLen));
            }

            Mat rgb = imageLoader.loadRgb(imageBytes);
            try {
                long detStartNs = System.nanoTime();
                DbPostProcessor.DetectionResult det = detector.detect(
                        rgb, thresh, boxThresh, unclipRatio, limitSideLen, minSideLen);
                long detMs = (System.nanoTime() - detStartNs) / 1_000_000L;

                List<List<List<Integer>>> boxes = new ArrayList<>(det.boxes().size());
                for (float[][] q : det.boxes()) {
                    boxes.add(toIntQuad(GeometryUtils.orderQuad(q)));
                }
                List<Double> scores = det.scores().stream()
                        .map(score -> score == null ? null : round3(score.doubleValue()))
                        .toList();
                return new OcrDetectResponse(boxes, scores, rgb.cols(), rgb.rows(), detMs);
            } finally {
                rgb.release();
            }
        } catch (RuntimeException ex) {
            observation.error(ex);
            throw ex;
        } finally {
            observation.stop();
        }
    }

    public OcrModelInfoResponse modelInfo() {
        return new OcrModelInfoResponse(
                detector.modelDetails(),
                recognizer.modelDetails(),
                recognizer.charsetSize());
    }

    private record CropJob(int lineIndex, boolean upright, LongLineStitcher.WindowPlan plan) {
    }

    private record RecognizedLineCandidate(String text, double score, double weightedScore) {
    }

    private Map<Integer, RecognizedLineCandidate> recognizeQuads(
            Mat rgb,
            List<float[][]> quads,
            boolean tryVertical,
            boolean try180) {
        double padX = properties.recognizer().cropPadX();
        double padY = properties.recognizer().cropPadY();
        int maxRatio = properties.recognizer().maxRatio();

        List<CropJob> jobs = new ArrayList<>();
        List<Mat> allPieces = new ArrayList<>();

        try {
            for (int li = 0; li < quads.size(); li++) {
                float[][] q = quads.get(li);
                double[] wh = GeometryUtils.quadSize(q);
                boolean vertical = wh[1] > 1.5 * wh[0];
                double shortSide = Math.min(wh[0], wh[1]);
                float[][] expanded = vertical
                        ? GeometryUtils.expandQuad(q, shortSide * padY, shortSide * padX)
                        : GeometryUtils.expandQuad(q, shortSide * padX, shortSide * padY);

                Mat crop = GeometryUtils.warpCrop(rgb, expanded);
                try {
                    if (crop.rows() < 6 || crop.cols() < 6) {
                        continue;
                    }
                    addOrientationJob(li, true, crop, maxRatio, jobs, allPieces);

                    if (vertical && tryVertical) {
                        Mat cw = new Mat();
                        Mat ccw = new Mat();
                        try {
                            Core.rotate(crop, cw, Core.ROTATE_90_CLOCKWISE);
                            Core.rotate(crop, ccw, Core.ROTATE_90_COUNTERCLOCKWISE);
                            addOrientationJob(li, false, cw, maxRatio, jobs, allPieces);
                            addOrientationJob(li, false, ccw, maxRatio, jobs, allPieces);
                        } finally {
                            cw.release();
                            ccw.release();
                        }
                    } else if (try180) {
                        Mat r180 = new Mat();
                        try {
                            Core.rotate(crop, r180, Core.ROTATE_180);
                            addOrientationJob(li, false, r180, maxRatio, jobs, allPieces);
                        } finally {
                            r180.release();
                        }
                    }
                } finally {
                    crop.release();
                }
            }

            if (allPieces.isEmpty()) {
                return Map.of();
            }

            List<CtcDecoder.DecodedLine> decoded = recognizer.recognizeBatch(allPieces);
            Map<Integer, RecognizedLineCandidate> bestByLine = new LinkedHashMap<>();
            int cursor = 0;

            for (CropJob job : jobs) {
                int count = job.plan().windows().size();
                List<CtcDecoder.DecodedLine> slice = decoded.subList(cursor, cursor + count);
                cursor += count;

                LongLineStitcher.StitchedResult stitched = LongLineStitcher.stitch(
                        job.plan().windows(), job.plan().stitches(), slice);
                double weighted = job.upright() ? stitched.score() : stitched.score() - ROTATION_PENALTY;
                RecognizedLineCandidate existing = bestByLine.get(job.lineIndex());
                if (existing == null || weighted > existing.weightedScore()) {
                    bestByLine.put(job.lineIndex(), new RecognizedLineCandidate(
                            stitched.text(), stitched.score(), weighted));
                }
            }
            return bestByLine;
        } finally {
            for (CropJob job : jobs) {
                job.plan().releaseAll();
            }
        }
    }

    private static void addOrientationJob(
            int lineIndex,
            boolean upright,
            Mat variant,
            int maxRatio,
            List<CropJob> jobs,
            List<Mat> allPieces) {
        LongLineStitcher.WindowPlan plan = LongLineStitcher.lineWindows(variant, maxRatio);
        jobs.add(new CropJob(lineIndex, upright, plan));
        for (LongLineStitcher.LineWindow w : plan.windows()) {
            allPieces.add(w.crop());
        }
    }

    private static OcrResponse assembleResponse(
            List<List<LayoutAnalyzer.LineGroup>> paragraphs,
            int width,
            int height,
            OcrResponse.OcrTimingResponse timing,
            boolean includeBlocks,
            boolean includeLines) {
        List<OcrResponse.OcrBlockResponse> blocks = new ArrayList<>(paragraphs.size());
        List<OcrResponse.OcrLineResponse> lines = new ArrayList<>();
        List<String> blockTexts = new ArrayList<>(paragraphs.size());

        for (List<LayoutAnalyzer.LineGroup> para : paragraphs) {
            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            List<List<List<Integer>>> blockBoxes = new ArrayList<>();
            List<String> paraLineTexts = new ArrayList<>(para.size());
            double weightedRec = 0.0;
            double weightSum = 0.0;
            double detSum = 0.0;
            List<Integer> lineIndices = new ArrayList<>(para.size());

            int blockIndex = blocks.size();
            for (LayoutAnalyzer.LineGroup ln : para) {
                minX = Math.min(minX, ln.rect()[0]);
                minY = Math.min(minY, ln.rect()[1]);
                maxX = Math.max(maxX, ln.rect()[2]);
                maxY = Math.max(maxY, ln.rect()[3]);

                List<List<List<Integer>>> lineQuads = new ArrayList<>(ln.quads().size());
                for (float[][] q : ln.quads()) {
                    List<List<Integer>> iq = toIntQuad(q);
                    lineQuads.add(iq);
                    blockBoxes.add(iq);
                }

                paraLineTexts.add(ln.text());
                int len = Math.max(ln.text().length(), 1);
                weightedRec += ln.recScore() * len;
                weightSum += len;
                detSum += ln.detScore();

                int lineIdx = lines.size();
                lineIndices.add(lineIdx);
                lines.add(new OcrResponse.OcrLineResponse(
                        ln.text(),
                        toIntRect(ln.rect()),
                        lineQuads,
                        ln.parts(),
                        round3(ln.recScore()),
                        round3(ln.detScore()),
                        blockIndex));
            }

            String blockText = String.join("\n", paraLineTexts);
            blockTexts.add(blockText);
            blocks.add(new OcrResponse.OcrBlockResponse(
                    toIntRect(new double[] { minX, minY, maxX, maxY }),
                    blockBoxes,
                    blockText,
                    round3(weightSum > 0 ? weightedRec / weightSum : 0.0),
                    round3(detSum / para.size()),
                    lineIndices));
        }

        String fullText = String.join("\n\n", blockTexts);
        return new OcrResponse(
                fullText,
                includeBlocks ? blocks : null,
                includeLines ? lines : null,
                width,
                height,
                timing);
    }

    private static List<List<Integer>> toIntRect(double[] r) {
        int x0 = (int) r[0];
        int y0 = (int) r[1];
        int x1 = (int) r[2];
        int y1 = (int) r[3];
        return List.of(
                List.of(x0, y0),
                List.of(x1, y0),
                List.of(x1, y1),
                List.of(x0, y1));
    }

    private static List<List<Integer>> toIntQuad(float[][] q) {
        List<List<Integer>> pts = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            pts.add(List.of(Math.round(q[i][0]), Math.round(q[i][1])));
        }
        return pts;
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
