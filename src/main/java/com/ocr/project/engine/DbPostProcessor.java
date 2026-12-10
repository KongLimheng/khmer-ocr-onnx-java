package com.ocr.project.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.operation.buffer.BufferOp;
import org.locationtech.jts.operation.buffer.BufferParameters;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.RotatedRect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/**
 * DBNet / DBNet++ post-processor matching
 * {@code anaksor.db_boxes.boxes_from_map}.
 */
public final class DbPostProcessor {

    private static final double MIN_SIDE = 3.0;
    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory();
    private static final BufferParameters ROUND_BUFFER = new BufferParameters(8, BufferParameters.CAP_ROUND,
            BufferParameters.JOIN_ROUND, BufferParameters.DEFAULT_MITRE_LIMIT);

    public record DetectionResult(List<float[][]> boxes, List<Double> scores) {
    }

    private DbPostProcessor() {
    }

    public static DetectionResult boxesFromMap(
            Mat probMat,
            int srcHeight,
            int srcWidth,
            double thresh,
            double boxThresh,
            double unclipRatio,
            int maxCandidates,
            String scoreMode,
            boolean dilate) {
        OpenCvLoader.ensureLoaded();

        int height = probMat.rows();
        int width = probMat.cols();
        Mat mask = new Mat();
        Mat hierarchy = new Mat();
        List<MatOfPoint> contours = new ArrayList<>();

        try {
            Imgproc.threshold(probMat, mask, thresh, 255.0, Imgproc.THRESH_BINARY);
            mask.convertTo(mask, CvType.CV_8UC1);
            if (dilate) {
                Mat kernel = Mat.ones(new Size(2, 2), CvType.CV_8UC1);
                try {
                    Imgproc.dilate(mask, mask, kernel);
                } finally {
                    kernel.release();
                }
            }

            Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE);
            int limit = Math.min(contours.size(), maxCandidates);

            List<float[][]> boxes = new ArrayList<>();
            List<Double> scores = new ArrayList<>();

            for (int idx = 0; idx < limit; idx++) {
                MatOfPoint contour = contours.get(idx);
                Point[] contourPts = contour.toArray();
                if (contourPts.length < 3) {
                    continue;
                }

                QuadFit initial = minAreaQuad(contourPts);
                if (initial.shortSide() < MIN_SIDE) {
                    continue;
                }

                double score = "slow".equals(scoreMode)
                        ? meanInPolygon(probMat, contourPts, width, height)
                        : meanInQuad(probMat, initial.quad(), width, height);
                if (score < boxThresh) {
                    continue;
                }

                Point[] grown = unclip(initial.quad(), unclipRatio);
                if (grown == null || grown.length < 3) {
                    continue;
                }

                QuadFit expanded = minAreaQuad(grown);
                if (expanded.shortSide() < MIN_SIDE + 2.0) {
                    continue;
                }

                float[][] scaled = new float[4][2];
                for (int p = 0; p < 4; p++) {
                    double sx = Math.round(expanded.quad()[p][0] / (double) width * srcWidth);
                    double sy = Math.round(expanded.quad()[p][1] / (double) height * srcHeight);
                    scaled[p][0] = (float) Math.clamp(sx, 0.0, srcWidth);
                    scaled[p][1] = (float) Math.clamp(sy, 0.0, srcHeight);
                }
                boxes.add(scaled);
                scores.add(score);
            }
            return new DetectionResult(boxes, scores);
        } finally {
            mask.release();
            hierarchy.release();
            for (MatOfPoint c : contours) {
                c.release();
            }
        }
    }

    private record QuadFit(float[][] quad, double shortSide) {
    }

    private static QuadFit minAreaQuad(Point[] points) {
        MatOfPoint2f pts2f = new MatOfPoint2f(points);
        Mat boxPts = new Mat();
        try {
            RotatedRect rect = Imgproc.minAreaRect(pts2f);
            Imgproc.boxPoints(rect, boxPts);
            float[][] raw = new float[4][2];
            for (int i = 0; i < 4; i++) {
                raw[i][0] = (float) boxPts.get(i, 0)[0];
                raw[i][1] = (float) boxPts.get(i, 1)[0];
            }
            Arrays.sort(raw, Comparator.comparingDouble(p -> p[0]));
            float[] tl = raw[1][1] > raw[0][1] ? raw[0] : raw[1];
            float[] bl = raw[1][1] > raw[0][1] ? raw[1] : raw[0];
            float[] tr = raw[3][1] > raw[2][1] ? raw[2] : raw[3];
            float[] br = raw[3][1] > raw[2][1] ? raw[3] : raw[2];
            double shortSide = Math.min(rect.size.width, rect.size.height);
            return new QuadFit(new float[][] { tl, tr, br, bl }, shortSide);
        } finally {
            pts2f.release();
            boxPts.release();
        }
    }

    private static Point[] unclip(float[][] quad, double ratio) {
        Coordinate[] coords = new Coordinate[5];
        for (int i = 0; i < 4; i++) {
            coords[i] = new Coordinate(quad[i][0], quad[i][1]);
        }
        coords[4] = new Coordinate(quad[0][0], quad[0][1]);
        Polygon poly = GEOMETRY_FACTORY.createPolygon(coords);
        double area = poly.getArea();
        double length = poly.getLength();
        if (area <= 0.0 || length <= 0.0) {
            return null;
        }
        double distance = area * ratio / length;
        Geometry buffered = BufferOp.bufferOp(poly, distance, ROUND_BUFFER);
        if (buffered.isEmpty() || buffered.getNumGeometries() != 1 || !(buffered instanceof Polygon grownPoly)) {
            return null;
        }
        Coordinate[] exterior = grownPoly.getExteriorRing().getCoordinates();
        int count = Math.max(0, exterior.length - 1);
        Point[] out = new Point[count];
        for (int i = 0; i < count; i++) {
            out[i] = new Point(exterior[i].x, exterior[i].y);
        }
        return out;
    }

    private static double meanInPolygon(Mat probMat, Point[] pts, int w, int h) {
        int minX = w - 1;
        int maxX = 0;
        int minY = h - 1;
        int maxY = 0;
        for (Point p : pts) {
            int px = Math.clamp((int) p.x, 0, w - 1);
            int py = Math.clamp((int) p.y, 0, h - 1);
            minX = Math.min(minX, px);
            maxX = Math.max(maxX, px);
            minY = Math.min(minY, py);
            maxY = Math.max(maxY, py);
        }
        return maskedMean(probMat, pts, minX, maxX, minY, maxY);
    }

    private static double meanInQuad(Mat probMat, float[][] quad, int w, int h) {
        int minX = w - 1;
        int maxX = 0;
        int minY = h - 1;
        int maxY = 0;
        Point[] pts = new Point[4];
        for (int i = 0; i < 4; i++) {
            pts[i] = new Point(quad[i][0], quad[i][1]);
            minX = Math.min(minX, Math.clamp((int) Math.floor(quad[i][0]), 0, w - 1));
            maxX = Math.max(maxX, Math.clamp((int) Math.ceil(quad[i][0]), 0, w - 1));
            minY = Math.min(minY, Math.clamp((int) Math.floor(quad[i][1]), 0, h - 1));
            maxY = Math.max(maxY, Math.clamp((int) Math.ceil(quad[i][1]), 0, h - 1));
        }
        return maskedMean(probMat, pts, minX, maxX, minY, maxY);
    }

    private static double maskedMean(Mat probMat, Point[] pts, int x0, int x1, int y0, int y1) {
        if (x1 < x0 || y1 < y0) {
            return 0.0;
        }
        int maskW = x1 - x0 + 1;
        int maskH = y1 - y0 + 1;
        Mat mask = Mat.zeros(maskH, maskW, CvType.CV_8UC1);
        Point[] local = new Point[pts.length];
        for (int i = 0; i < pts.length; i++) {
            local[i] = new Point(Math.round(pts[i].x) - x0, Math.round(pts[i].y) - y0);
        }
        MatOfPoint localPoly = new MatOfPoint(local);
        Mat subProb = probMat.submat(y0, y1 + 1, x0, x1 + 1);
        try {
            Imgproc.fillPoly(mask, List.of(localPoly), new Scalar(1));
            return Core.mean(subProb, mask).val[0];
        } finally {
            localPoly.release();
            mask.release();
            subProb.release();
        }
    }
}
