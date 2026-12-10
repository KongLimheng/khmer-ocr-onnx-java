package com.ocr.project.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Reading-order layout analyzer matching {@code anaksor.layout}:
 * dominant-angle deskew, recursive XY-cut region splitting, row clustering, and paragraph assembly.
 */
public final class LayoutAnalyzer {

    private static final Set<Character> NUMERIC_CHARS = Set.of(
            '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
            '\u17E0', '\u17E1', '\u17E2', '\u17E3', '\u17E4',
            '\u17E5', '\u17E6', '\u17E7', '\u17E8', '\u17E9',
            '.', ',', ':', ';', '/', '-', '+', '(', ')', '%', '$',
            '\u17DB', '\u20AC', '\u00A3', '\u00A5', '#', '*'
    );

    public record RecognizedBox(
            float[][] quad,
            String text,
            double recScore,
            double detScore
    ) {
    }

    public record LineGroup(
            String text,
            double[] rect,
            double[] lrect,
            double height,
            List<float[][]> quads,
            List<String> parts,
            double recScore,
            double detScore
    ) {
    }

    private static final class BoxItem {
        final float[][] quad;
        final String text;
        final double recScore;
        final double detScore;
        final double[] rect;
        final double[] lrect;
        final boolean tilted;
        final double h;

        BoxItem(float[][] quad, String text, double recScore, double detScore,
                double[] rect, double[] lrect, boolean tilted, double h) {
            this.quad = quad;
            this.text = text;
            this.recScore = recScore;
            this.detScore = detScore;
            this.rect = rect;
            this.lrect = lrect;
            this.tilted = tilted;
            this.h = h;
        }
    }

    private LayoutAnalyzer() {
    }

    public static List<List<LineGroup>> analyze(List<RecognizedBox> items) {
        if (items.isEmpty()) {
            return List.of();
        }

        List<double[]> sizes = new ArrayList<>(items.size());
        List<Double> angles = new ArrayList<>();
        for (RecognizedBox box : items) {
            double[] wh = GeometryUtils.quadSize(box.quad());
            sizes.add(wh);
            if (wh[0] > 2.0 * wh[1]) {
                angles.add(GeometryUtils.quadAngle(box.quad()));
            }
        }
        double skew = angles.isEmpty() ? 0.0 : median(angles);
        if (Math.abs(skew) > 30.0) {
            skew = 0.0;
        }

        double rad = Math.toRadians(skew);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);

        List<BoxItem> mapped = new ArrayList<>(items.size());
        List<Double> heights = new ArrayList<>(items.size());
        for (int idx = 0; idx < items.size(); idx++) {
            RecognizedBox b = items.get(idx);
            double[] wh = sizes.get(idx);
            float[][] q = b.quad();

            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            double lMinX = Double.POSITIVE_INFINITY;
            double lMinY = Double.POSITIVE_INFINITY;
            double lMaxX = Double.NEGATIVE_INFINITY;
            double lMaxY = Double.NEGATIVE_INFINITY;

            for (int p = 0; p < 4; p++) {
                double x = q[p][0];
                double y = q[p][1];
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);

                double lx = cos * x + sin * y;
                double ly = -sin * x + cos * y;
                lMinX = Math.min(lMinX, lx);
                lMinY = Math.min(lMinY, ly);
                lMaxX = Math.max(lMaxX, lx);
                lMaxY = Math.max(lMaxY, ly);
            }

            boolean tilted = Math.abs(GeometryUtils.quadAngle(q) - skew) > 12.0;
            double h = tilted ? Math.min(wh[0], wh[1]) : wh[1];
            heights.add(h);
            mapped.add(new BoxItem(
                    q, b.text(), b.recScore(), b.detScore(),
                    new double[]{minX, minY, maxX, maxY},
                    new double[]{lMinX, lMinY, lMaxX, lMaxY},
                    tilted, h));
        }

        double medianH = median(heights);
        List<LineGroup> lines = new ArrayList<>();
        for (List<BoxItem> reg : regions(mapped, medianH, 0)) {
            for (List<BoxItem> row : rows(reg)) {
                lines.add(buildLine(row));
            }
        }
        return paragraphs(lines);
    }

    private record Gap(double size, double cutPos) {
    }

    private static List<Gap> gaps(double[] lo, double[] hi) {
        int n = lo.length;
        if (n == 0) {
            return List.of();
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> lo[i]));

        List<Gap> out = new ArrayList<>();
        double reach = hi[order[0]];
        for (int idx = 1; idx < n; idx++) {
            int k = order[idx];
            if (lo[k] > reach) {
                out.add(new Gap(lo[k] - reach, (reach + lo[k]) / 2.0));
            }
            reach = Math.max(reach, hi[k]);
        }
        out.sort((a, b) -> Double.compare(b.size(), a.size()));
        return out;
    }

    private static List<Double> rowWidths(List<BoxItem> items) {
        List<BoxItem> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparingDouble(it -> (it.lrect[1] + it.lrect[3]) / 2.0));
        List<List<BoxItem>> grouped = new ArrayList<>();
        List<BoxItem> cur = new ArrayList<>();
        double cy = 0.0;

        for (BoxItem it : sorted) {
            double y = (it.lrect[1] + it.lrect[3]) / 2.0;
            if (!cur.isEmpty() && Math.abs(y - cy) > 0.5 * it.h) {
                grouped.add(cur);
                cur = new ArrayList<>();
            }
            cur.add(it);
            double sum = 0.0;
            for (BoxItem c : cur) {
                sum += (c.lrect[1] + c.lrect[3]) / 2.0;
            }
            cy = sum / cur.size();
        }
        if (!cur.isEmpty()) {
            grouped.add(cur);
        }

        List<Double> widths = new ArrayList<>(grouped.size());
        for (List<BoxItem> row : grouped) {
            double minX = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            for (BoxItem c : row) {
                minX = Math.min(minX, c.lrect[0]);
                maxX = Math.max(maxX, c.lrect[2]);
            }
            widths.add(maxX - minX);
        }
        return widths;
    }

    private static boolean mostlyNumeric(List<BoxItem> items) {
        int total = 0;
        int num = 0;
        for (BoxItem it : items) {
            String t = it.text;
            for (int i = 0; i < t.length(); i++) {
                char ch = t.charAt(i);
                if (ch == ' ') {
                    continue;
                }
                total++;
                if (NUMERIC_CHARS.contains(ch)) {
                    num++;
                }
            }
        }
        return total > 0 && (double) num / total >= 0.6;
    }

    private static boolean isColumns(List<BoxItem> left, List<BoxItem> right, double gap, double mh) {
        if (left.size() < 2 || right.size() < 2) {
            return false;
        }
        if (mostlyNumeric(left) || mostlyNumeric(right)) {
            return false;
        }
        List<Double> wl = rowWidths(left);
        List<Double> wr = rowWidths(right);
        if (wl.size() < 2 || wr.size() < 2) {
            return false;
        }
        double w = Math.min(median(wl), median(wr));
        if (w < 3.0 * mh) {
            return false;
        }
        return w >= 2.5 * gap || Math.min(wl.size(), wr.size()) >= 3;
    }

    private static List<List<BoxItem>> regions(List<BoxItem> items, double mh, int depth) {
        if (items.size() <= 1 || depth > 200) {
            return List.of(items);
        }
        int n = items.size();
        double[] x0 = new double[n];
        double[] x1 = new double[n];
        double[] y0 = new double[n];
        double[] y1 = new double[n];
        for (int i = 0; i < n; i++) {
            double[] r = items.get(i).lrect;
            x0[i] = r[0];
            y0[i] = r[1];
            x1[i] = r[2];
            y1[i] = r[3];
        }

        List<Gap> gx = gaps(x0, x1);
        for (int i = 0; i < Math.min(3, gx.size()); i++) {
            Gap g = gx.get(i);
            if (g.size() < 0.6 * mh) {
                break;
            }
            List<BoxItem> left = new ArrayList<>();
            List<BoxItem> right = new ArrayList<>();
            for (BoxItem it : items) {
                if (it.lrect[2] <= g.cutPos()) {
                    left.add(it);
                } else {
                    right.add(it);
                }
            }
            if (isColumns(left, right, g.size(), mh)) {
                List<List<BoxItem>> merged = new ArrayList<>(regions(left, mh, depth + 1));
                merged.addAll(regions(right, mh, depth + 1));
                return merged;
            }
        }

        List<Gap> gy = gaps(y0, y1);
        if (!gy.isEmpty()) {
            double cutY = gy.getFirst().cutPos();
            List<BoxItem> top = new ArrayList<>();
            List<BoxItem> bot = new ArrayList<>();
            for (BoxItem it : items) {
                if (it.lrect[3] <= cutY) {
                    top.add(it);
                } else {
                    bot.add(it);
                }
            }
            if (!top.isEmpty() && !bot.isEmpty()) {
                List<List<BoxItem>> merged = new ArrayList<>(regions(top, mh, depth + 1));
                merged.addAll(regions(bot, mh, depth + 1));
                return merged;
            }
        }
        return List.of(items);
    }

    private static double verticalOverlap(double[] a, double[] b) {
        double inter = Math.min(a[3], b[3]) - Math.max(a[1], b[1]);
        return inter / Math.max(Math.min(a[3] - a[1], b[3] - b[1]), 1e-6);
    }

    private static final class RowBuilder {
        final List<BoxItem> members = new ArrayList<>();
        final List<Double> centers = new ArrayList<>();
        final List<Double> heights = new ArrayList<>();

        void add(BoxItem it, double cy) {
            members.add(it);
            centers.add(cy);
            heights.add(it.h);
        }
    }

    private static List<List<BoxItem>> rows(List<BoxItem> items) {
        List<BoxItem> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparingDouble(it -> it.lrect[0]));

        List<RowBuilder> lines = new ArrayList<>();
        for (BoxItem it : sorted) {
            double x0 = it.lrect[0];
            double y0 = it.lrect[1];
            double x1 = it.lrect[2];
            double y1 = it.lrect[3];
            double cy = (y0 + y1) / 2.0;
            RowBuilder best = null;
            double bestD = Double.POSITIVE_INFINITY;

            if (!it.tilted) {
                for (RowBuilder ln : lines) {
                    BoxItem last = ln.members.getLast();
                    if (last.tilted) {
                        continue;
                    }
                    double lx0 = last.lrect[0];
                    double lx1 = last.lrect[2];
                    double vov = verticalOverlap(last.lrect, it.lrect);
                    double ratio = Math.max(it.h, last.h) / Math.max(Math.min(it.h, last.h), 1e-6);
                    if (vov < 0.5 || ratio >= 3.0 || (ratio >= 2.0 && vov < 0.8)) {
                        continue;
                    }
                    double h = Math.max(it.h, median(ln.heights));
                    double d = Math.abs(cy - median(ln.centers)) / h;
                    if (lx1 - x0 > 0.3 * Math.min(x1 - x0, lx1 - lx0) && !(vov >= 0.8 && d < 0.25)) {
                        continue;
                    }
                    if (d < 0.5 && d < bestD) {
                        best = ln;
                        bestD = d;
                    }
                }
            }

            if (best == null) {
                RowBuilder rb = new RowBuilder();
                rb.add(it, cy);
                lines.add(rb);
            } else {
                best.add(it, cy);
            }
        }

        lines.sort(Comparator.comparingDouble(rb -> median(rb.centers)));
        List<List<BoxItem>> out = new ArrayList<>(lines.size());
        for (RowBuilder rb : lines) {
            out.add(rb.members);
        }
        return out;
    }

    private static LineGroup buildLine(List<BoxItem> boxes) {
        StringBuilder text = new StringBuilder();
        double minRx = Double.POSITIVE_INFINITY;
        double minRy = Double.POSITIVE_INFINITY;
        double maxRx = Double.NEGATIVE_INFINITY;
        double maxRy = Double.NEGATIVE_INFINITY;
        double minLx = Double.POSITIVE_INFINITY;
        double minLy = Double.POSITIVE_INFINITY;
        double maxLx = Double.NEGATIVE_INFINITY;
        double maxLy = Double.NEGATIVE_INFINITY;

        List<Double> hs = new ArrayList<>(boxes.size());
        List<float[][]> quads = new ArrayList<>(boxes.size());
        List<String> parts = new ArrayList<>(boxes.size());
        double weightedRec = 0.0;
        double weightSum = 0.0;
        double detSum = 0.0;

        for (BoxItem b : boxes) {
            if (!b.text.isEmpty()) {
                if (!text.isEmpty()) {
                    text.append(' ');
                }
                text.append(b.text);
            }
            minRx = Math.min(minRx, b.rect[0]);
            minRy = Math.min(minRy, b.rect[1]);
            maxRx = Math.max(maxRx, b.rect[2]);
            maxRy = Math.max(maxRy, b.rect[3]);
            minLx = Math.min(minLx, b.lrect[0]);
            minLy = Math.min(minLy, b.lrect[1]);
            maxLx = Math.max(maxLx, b.lrect[2]);
            maxLy = Math.max(maxLy, b.lrect[3]);
            hs.add(b.h);
            quads.add(b.quad);
            parts.add(b.text);

            int len = Math.max(b.text.length(), 1);
            weightedRec += b.recScore * len;
            weightSum += len;
            detSum += b.detScore;
        }

        return new LineGroup(
                text.toString().trim(),
                new double[]{minRx, minRy, maxRx, maxRy},
                new double[]{minLx, minLy, maxLx, maxLy},
                median(hs),
                quads,
                parts,
                weightSum > 0 ? weightedRec / weightSum : 0.0,
                detSum / boxes.size());
    }

    private static List<List<LineGroup>> paragraphs(List<LineGroup> lines) {
        List<List<LineGroup>> blocks = new ArrayList<>();
        for (LineGroup ln : lines) {
            if (!blocks.isEmpty()) {
                LineGroup last = blocks.getLast().getLast();
                double[] a = last.lrect();
                double[] b = ln.lrect();
                double h = Math.max(ln.height(), last.height());
                double gap = b[1] - a[3];
                double xov = Math.min(a[2], b[2]) - Math.max(a[0], b[0]);
                boolean aligned = Math.abs(b[0] - a[0]) < 1.5 * h;
                boolean similar = 0.7 < ln.height() / Math.max(last.height(), 1e-6)
                        && ln.height() / Math.max(last.height(), 1e-6) < 1.4;
                if (-0.3 * h < gap && gap < 0.9 * h && similar && (xov > 0 || aligned)) {
                    blocks.getLast().add(ln);
                    continue;
                }
            }
            List<LineGroup> para = new ArrayList<>();
            para.add(ln);
            blocks.add(para);
        }
        return blocks;
    }

    private static double median(List<Double> values) {
        if (values.isEmpty()) {
            return 0.0;
        }
        double[] arr = new double[values.size()];
        for (int i = 0; i < values.size(); i++) {
            arr[i] = values.get(i);
        }
        Arrays.sort(arr);
        int mid = arr.length / 2;
        if (arr.length % 2 == 0) {
            return (arr[mid - 1] + arr[mid]) / 2.0;
        }
        return arr[mid];
    }
}
