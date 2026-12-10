package com.ocr.project.engine;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Polygon;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.RotatedRect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Quad geometry helpers matching {@code anaksor.geometry}:
 * clockwise ordering (TL, TR, BR, BL), size/angle computation, axis-aligned expansion,
 * perspective warping, and contained-fragment filtering.
 */
public final class GeometryUtils {

    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory();

    private GeometryUtils() {
    }

    public static float[][] orderQuad(float[][] pts) {
        OpenCvLoader.ensureLoaded();
        float[][] four = pts;
        if (pts.length != 4) {
            Point[] cvPts = new Point[pts.length];
            for (int i = 0; i < pts.length; i++) {
                cvPts[i] = new Point(pts[i][0], pts[i][1]);
            }
            MatOfPoint2f matPts = new MatOfPoint2f(cvPts);
            Mat boxMat = new Mat();
            try {
                RotatedRect rect = Imgproc.minAreaRect(matPts);
                Imgproc.boxPoints(rect, boxMat);
                four = new float[4][2];
                for (int i = 0; i < 4; i++) {
                    four[i][0] = (float) boxMat.get(i, 0)[0];
                    four[i][1] = (float) boxMat.get(i, 1)[0];
                }
            } finally {
                matPts.release();
                boxMat.release();
            }
        }

        double cx = 0.0;
        double cy = 0.0;
        for (float[] p : four) {
            cx += p[0];
            cy += p[1];
        }
        cx /= 4.0;
        cy /= 4.0;

        final float[][] quadPoints = four;
        final double meanX = cx;
        final double meanY = cy;
        Integer[] indices = {0, 1, 2, 3};
        Arrays.sort(indices, Comparator.comparingDouble(
                idx -> Math.atan2(quadPoints[idx][1] - meanY, quadPoints[idx][0] - meanX)));

        float[][] sorted = new float[4][2];
        int tlIdx = 0;
        double minSum = Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            sorted[i][0] = quadPoints[indices[i]][0];
            sorted[i][1] = quadPoints[indices[i]][1];
            double sum = sorted[i][0] + sorted[i][1];
            if (sum < minSum) {
                minSum = sum;
                tlIdx = i;
            }
        }

        float[][] rolled = new float[4][2];
        for (int i = 0; i < 4; i++) {
            rolled[i] = sorted[(tlIdx + i) % 4];
        }
        return rolled;
    }

    public static double[] quadSize(float[][] q) {
        double w = (norm(q[1], q[0]) + norm(q[2], q[3])) / 2.0;
        double h = (norm(q[3], q[0]) + norm(q[2], q[1])) / 2.0;
        return new double[]{w, h};
    }

    public static double quadAngle(float[][] q) {
        return Math.toDegrees(Math.atan2(q[1][1] - q[0][1], q[1][0] - q[0][0]));
    }

    public static float[][] expandQuad(float[][] q, double padX, double padY) {
        double ux0 = q[1][0] - q[0][0];
        double ux1 = q[1][1] - q[0][1];
        double uxNorm = Math.hypot(ux0, ux1) + 1e-6;
        ux0 /= uxNorm;
        ux1 /= uxNorm;

        double uy0 = q[3][0] - q[0][0];
        double uy1 = q[3][1] - q[0][1];
        double uyNorm = Math.hypot(uy0, uy1) + 1e-6;
        uy0 /= uyNorm;
        uy1 /= uyNorm;

        return new float[][]{
                {(float) (q[0][0] - ux0 * padX - uy0 * padY), (float) (q[0][1] - ux1 * padX - uy1 * padY)},
                {(float) (q[1][0] + ux0 * padX - uy0 * padY), (float) (q[1][1] + ux1 * padX - uy1 * padY)},
                {(float) (q[2][0] + ux0 * padX + uy0 * padY), (float) (q[2][1] + ux1 * padX + uy1 * padY)},
                {(float) (q[3][0] - ux0 * padX + uy0 * padY), (float) (q[3][1] - ux1 * padX + uy1 * padY)}
        };
    }

    /**
     * Perspective-warps the quad region from {@code rgbImg} into an upright {@link Mat}.
     * Caller owns the returned {@link Mat} and must call {@link Mat#release()}.
     */
    public static Mat warpCrop(Mat rgbImg, float[][] q) {
        OpenCvLoader.ensureLoaded();
        double[] wh = quadSize(q);
        int w = Math.max((int) Math.round(wh[0]), 2);
        int h = Math.max((int) Math.round(wh[1]), 2);

        Mat src = new Mat(4, 1, CvType.CV_32FC2);
        Mat dst = new Mat(4, 1, CvType.CV_32FC2);
        Mat m = null;
        Mat out = new Mat();
        try {
            src.put(0, 0,
                    q[0][0], q[0][1],
                    q[1][0], q[1][1],
                    q[2][0], q[2][1],
                    q[3][0], q[3][1]);
            dst.put(0, 0,
                    0, 0,
                    w, 0,
                    w, h,
                    0, h);
            m = Imgproc.getPerspectiveTransform(src, dst);
            Imgproc.warpPerspective(rgbImg, out, m, new Size(w, h), Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE, new Scalar(0, 0, 0));
            return out;
        } catch (RuntimeException ex) {
            out.release();
            throw ex;
        } finally {
            src.release();
            dst.release();
            if (m != null) {
                m.release();
            }
        }
    }

    /**
     * Filters out contained fragments (e.g. detached Khmer vowels/subscripts) and duplicate boxes,
     * while preserving single-line boxes that lie inside a taller multi-line box.
     */
    public static List<Integer> dropContained(List<float[][]> quads, double minInside) {
        int n = quads.size();
        if (n < 2) {
            List<Integer> all = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                all.add(i);
            }
            return all;
        }

        Polygon[] polys = new Polygon[n];
        double[] areas = new double[n];
        double[] sides = new double[n];
        double[] minX = new double[n];
        double[] minY = new double[n];
        double[] maxX = new double[n];
        double[] maxY = new double[n];

        for (int i = 0; i < n; i++) {
            float[][] q = quads.get(i);
            polys[i] = toPolygon(q);
            areas[i] = polys[i].getArea();
            double[] wh = quadSize(q);
            sides[i] = Math.min(wh[0], wh[1]);
            minX[i] = Math.min(Math.min(q[0][0], q[1][0]), Math.min(q[2][0], q[3][0]));
            minY[i] = Math.min(Math.min(q[0][1], q[1][1]), Math.min(q[2][1], q[3][1]));
            maxX[i] = Math.max(Math.max(q[0][0], q[1][0]), Math.max(q[2][0], q[3][0]));
            maxY[i] = Math.max(Math.max(q[0][1], q[1][1]), Math.max(q[2][1], q[3][1]));
        }

        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> areas[i]));

        Set<Integer> drop = new HashSet<>();
        for (int i : order) {
            if (areas[i] <= 0.0 || !polys[i].isValid()) {
                continue;
            }
            for (int j = 0; j < n; j++) {
                if (j == i || drop.contains(j) || areas[j] <= areas[i]) {
                    continue;
                }
                if (minX[j] > maxX[i] || minY[j] > maxY[i] || maxX[j] < minX[i] || maxY[j] < minY[i]) {
                    continue;
                }
                if (!polys[j].isValid()) {
                    continue;
                }
                double inter = polys[i].intersection(polys[j]).getArea();
                double ratio = sides[i] / Math.max(sides[j], 1e-6);
                if (inter >= minInside * areas[i] && (ratio < 0.4 || ratio > 0.75)) {
                    drop.add(i);
                    break;
                }
            }
        }

        List<Integer> keep = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (!drop.contains(i)) {
                keep.add(i);
            }
        }
        return keep;
    }

    public static Polygon toPolygon(float[][] quad) {
        Coordinate[] coords = new Coordinate[5];
        for (int i = 0; i < 4; i++) {
            coords[i] = new Coordinate(quad[i][0], quad[i][1]);
        }
        coords[4] = new Coordinate(quad[0][0], quad[0][1]);
        return GEOMETRY_FACTORY.createPolygon(coords);
    }

    private static double norm(float[] a, float[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }
}
