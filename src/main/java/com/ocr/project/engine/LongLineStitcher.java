package com.ocr.project.engine;

import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

/**
 * Overlapping-window splitter and CTC-position cluster stitcher for wide text lines,
 * matching {@code anaksor.longline}.
 */
public final class LongLineStitcher {

    private static final double DEFAULT_OVERLAP = 3.0;
    private static final double DEFAULT_FILL = 0.9;

    public record LineWindow(Mat crop, int x0, int x1) {
    }

    public record WindowPlan(List<LineWindow> windows, int[] stitches) {
        public void releaseAll() {
            for (LineWindow w : windows) {
                w.crop().release();
            }
        }
    }

    public record StitchedResult(String text, double score) {
    }

    private record Cluster(double xFrac, List<CtcDecoder.CharPosition> chars) {
    }

    private LongLineStitcher() {
    }

    /**
     * Splits {@code rgbCrop} into overlapping horizontal windows when its aspect ratio exceeds
     * {@code maxRatio}. Caller must call {@link WindowPlan#releaseAll()} when finished.
     */
    public static WindowPlan lineWindows(Mat rgbCrop, int maxRatio) {
        OpenCvLoader.ensureLoaded();
        int h = rgbCrop.rows();
        int w = rgbCrop.cols();
        if (w <= (double) maxRatio * h) {
            return new WindowPlan(List.of(new LineWindow(rgbCrop.clone(), 0, w)), new int[0]);
        }

        double win = Math.min((double) maxRatio * h,
                Math.max(DEFAULT_FILL * maxRatio * h, 2.5 * DEFAULT_OVERLAP * h));
        double ov = Math.min(DEFAULT_OVERLAP * h, 0.4 * win);
        int n = (int) Math.ceil((w - ov) / (win - ov));
        double step = (w - ov) / n;

        int[][] spans = new int[n][2];
        for (int i = 0; i < n; i++) {
            int x0 = (int) Math.round(i * step);
            int x1 = (int) Math.round(Math.min(w, i * step + step + ov));
            spans[i][0] = x0;
            spans[i][1] = x1;
        }
        spans[n - 1][1] = w;

        double[] prof = smoothedInkProfile(rgbCrop);
        int[] stitches = new int[Math.max(0, n - 1)];
        for (int i = 0; i < n - 1; i++) {
            int x1 = spans[i][1];
            int x0Next = spans[i + 1][0];
            double mid = (x0Next + x1) / 2.0;
            int lo = Math.max(0, (int) (mid - ov / 6.0));
            int hi = Math.min(w, (int) (mid + ov / 6.0) + 1);
            if (hi <= lo) {
                stitches[i] = Math.clamp((int) Math.round(mid), 0, w - 1);
                continue;
            }
            int bestCol = lo;
            double bestVal = Double.MAX_VALUE;
            for (int col = lo; col < hi; col++) {
                double val = prof[col] + 0.01 * Math.abs(col - mid);
                if (val < bestVal) {
                    bestVal = val;
                    bestCol = col;
                }
            }
            stitches[i] = bestCol;
        }

        List<LineWindow> windows = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Mat sub = rgbCrop.colRange(spans[i][0], spans[i][1]).clone();
            windows.add(new LineWindow(sub, spans[i][0], spans[i][1]));
        }
        return new WindowPlan(windows, stitches);
    }

    public static StitchedResult stitch(
            List<LineWindow> windows,
            int[] stitches,
            List<CtcDecoder.DecodedLine> results) {
        if (windows.isEmpty() || results.isEmpty()) {
            return new StitchedResult("", 0.0);
        }
        if (windows.size() == 1) {
            CtcDecoder.DecodedLine single = results.getFirst();
            return new StitchedResult(KhmerTextNormalizer.normalize(single.text()), single.score());
        }

        StringBuilder raw = new StringBuilder();
        double probSum = 0.0;
        int probCount = 0;

        for (int i = 0; i < windows.size(); i++) {
            LineWindow win = windows.get(i);
            double lo = i > 0 ? stitches[i - 1] : Double.NEGATIVE_INFINITY;
            double hi = i < stitches.length ? stitches[i] : Double.POSITIVE_INFINITY;
            List<Cluster> clusters = groupClusters(results.get(i).positions());
            for (Cluster cluster : clusters) {
                double px = win.x0() + cluster.xFrac() * (win.x1() - win.x0());
                if (px >= lo && px < hi) {
                    for (CtcDecoder.CharPosition cp : cluster.chars()) {
                        raw.append(cp.ch());
                        probSum += cp.prob();
                        probCount++;
                    }
                }
            }
        }

        String normalized = KhmerTextNormalizer.normalize(raw.toString());
        double score = probCount > 0 ? probSum / probCount : 0.0;
        return new StitchedResult(normalized, score);
    }

    private static List<Cluster> groupClusters(List<CtcDecoder.CharPosition> chars) {
        List<Cluster> out = new ArrayList<>();
        for (CtcDecoder.CharPosition cp : chars) {
            if (!out.isEmpty()) {
                Cluster last = out.getLast();
                String prevCh = last.chars().getLast().ch();
                boolean attachToPrev = isClusterContinuation(cp.ch(), prevCh);
                if (attachToPrev) {
                    last.chars().add(cp);
                    continue;
                }
            }
            List<CtcDecoder.CharPosition> list = new ArrayList<>();
            list.add(cp);
            out.add(new Cluster(cp.xFrac(), list));
        }
        return out;
    }

    private static boolean isClusterContinuation(String ch, String prevCh) {
        if (ch.length() == 1) {
            char c = ch.charAt(0);
            if (KhmerTextNormalizer.isMark(c) || c == KhmerTextNormalizer.COENG) {
                return true;
            }
        }
        return prevCh.length() == 1 && prevCh.charAt(0) == KhmerTextNormalizer.COENG;
    }

    private static double[] smoothedInkProfile(Mat rgbCrop) {
        Mat gray = new Mat();
        Mat bw = new Mat();
        try {
            Imgproc.cvtColor(rgbCrop, gray, Imgproc.COLOR_RGB2GRAY);
            Imgproc.threshold(gray, bw, 0, 255, Imgproc.THRESH_BINARY | Imgproc.THRESH_OTSU);
            int h = bw.rows();
            int w = bw.cols();
            byte[] data = new byte[h * w];
            bw.get(0, 0, data);

            long borderSum = 0;
            int borderCount = 0;
            for (int x = 0; x < w; x++) {
                borderSum += (data[x] & 0xFF);
                borderSum += (data[(h - 1) * w + x] & 0xFF);
                borderCount += 2;
            }
            for (int y = 0; y < h; y++) {
                borderSum += (data[y * w] & 0xFF);
                borderSum += (data[y * w + (w - 1)] & 0xFF);
                borderCount += 2;
            }
            boolean darkBackground = (borderSum / (double) Math.max(borderCount, 1)) < 127.0;

            double[] ink = new double[w];
            for (int y = 0; y < h; y++) {
                int rowOffset = y * w;
                for (int x = 0; x < w; x++) {
                    int val = data[rowOffset + x] & 0xFF;
                    boolean isInk = darkBackground ? (val > 0) : (val == 0);
                    if (isInk) {
                        ink[x] += 1.0;
                    }
                }
            }

            double[] smoothed = new double[w];
            for (int x = 0; x < w; x++) {
                double sum = ink[x];
                if (x > 0) {
                    sum += ink[x - 1];
                }
                if (x + 1 < w) {
                    sum += ink[x + 1];
                }
                smoothed[x] = sum / 3.0;
            }
            return smoothed;
        } finally {
            gray.release();
            bw.release();
        }
    }
}
