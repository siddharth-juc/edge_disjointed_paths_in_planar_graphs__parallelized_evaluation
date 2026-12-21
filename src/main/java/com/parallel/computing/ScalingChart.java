package com.parallel.computing;

import javax.imageio.ImageIO;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

import java.io.IOException;
import java.io.Writer;

import java.nio.file.Files;
import java.nio.file.Path;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draws the {@link ScalingBench} CSV as a chart, writing a PNG and an SVG from the same drawing code.
 *
 * <pre>
 * java -Djava.awt.headless=true -cp target/classes com.parallel.computing.ScalingChart \
 *      --in scaling.csv --out scaling --metric speedup
 * </pre>
 *
 * Flags: {@code --in file.csv}, {@code --out prefix} (writes {@code prefix.png} and {@code prefix.svg}),
 * {@code --metric speedup|ms}, {@code --variant vertex|edge|both}, {@code --title text}.
 * No dependencies: {@code java.awt} for the raster output and plain text for the vector one.
 */
public final class ScalingChart {

    private static final Log.Logger LOG = Log.of(ScalingChart.class);

    private static final int WIDTH = 960;
    private static final int HEIGHT = 580;
    private static final int LEFT = 78;
    private static final int RIGHT = 210;
    private static final int TOP = 56;
    private static final int BOTTOM = 62;

    private static final String[] PALETTE = {
            "#1f77b4", "#ff7f0e", "#2ca02c", "#d62728", "#9467bd",
            "#8c564b", "#e377c2", "#7f7f7f", "#bcbd22", "#17becf"};

    private ScalingChart() {}

    /** One CSV row, reduced to what the chart needs. */
    record Row(String dataset, String variant, int threads, double medianMs, double speedup) {}

    public static void main(String[] args) throws IOException {
        System.setProperty("java.awt.headless", "true");

        Path in = Path.of("scaling.csv");
        String outPrefix = "scaling";
        String metric = "speedup";
        String variantFilter = "both";
        String title = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--in" -> in = Path.of(args[++i]);
                case "--out" -> outPrefix = args[++i];
                case "--metric" -> metric = args[++i];
                case "--variant" -> variantFilter = args[++i];
                case "--title" -> title = args[++i];
                default -> throw new IllegalArgumentException("unknown argument: " + args[i]);
            }
        }

        List<Row> rows = readCsv(in);
        if (rows.isEmpty()) {
            LOG.error("%s holds no measurement rows", in);
            return;
        }

        Map<String, List<Row>> series = group(rows, variantFilter);
        if (series.isEmpty()) {
            LOG.error("no rows match --variant %s", variantFilter);
            return;
        }

        boolean speedupMetric = !metric.equalsIgnoreCase("ms") && !metric.equalsIgnoreCase("median_ms");
        String chartTitle = title != null ? title
                : (speedupMetric ? "Speedup against one thread" : "Median query time");
        String yLabel = speedupMetric ? "speedup (x)" : "median time (ms)";

        Path png = Path.of(outPrefix + ".png");
        Path svg = Path.of(outPrefix + ".svg");
        draw(new AwtCanvas(WIDTH, HEIGHT), series, chartTitle, yLabel, speedupMetric, png);
        draw(new SvgCanvas(WIDTH, HEIGHT), series, chartTitle, yLabel, speedupMetric, svg);
        LOG.info("wrote %s and %s (%d series)", png, svg, series.size());
    }

    // ------------------------------------------------------------------ csv

    static List<Row> readCsv(Path path) throws IOException {
        List<Row> rows = new ArrayList<>();
        List<String> lines = Files.readAllLines(path);
        if (lines.isEmpty()) return rows;
        String header = lines.get(0);
        String[] cols = header.split(",");
        int iDataset = indexOf(cols, "dataset");
        int iVariant = indexOf(cols, "variant");
        int iThreads = indexOf(cols, "threads");
        int iMedian = indexOf(cols, "median_ms");
        int iSpeedup = indexOf(cols, "speedup");
        if (iDataset < 0 || iThreads < 0 || iMedian < 0) {
            throw new IOException("missing required columns in " + path + ": need dataset, threads, median_ms");
        }
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty()) continue;
            String[] f = line.split(",");
            try {
                rows.add(new Row(f[iDataset],
                        iVariant >= 0 ? f[iVariant] : "",
                        Integer.parseInt(f[iThreads]),
                        Double.parseDouble(f[iMedian]),
                        iSpeedup >= 0 ? Double.parseDouble(f[iSpeedup]) : 1.0));
            } catch (RuntimeException e) {
                LOG.warn("skipping malformed row %d: %s", i + 1, line);
            }
        }
        return rows;
    }

    private static int indexOf(String[] cols, String name) {
        for (int i = 0; i < cols.length; i++) if (cols[i].trim().equals(name)) return i;
        return -1;
    }

    static Map<String, List<Row>> group(List<Row> rows, String variantFilter) {
        boolean both = variantFilter.equalsIgnoreCase("both");
        Map<String, List<Row>> series = new LinkedHashMap<>();
        for (Row r : rows) {
            if (!both && !r.variant().equalsIgnoreCase(variantFilter)) continue;
            String key = both ? r.dataset() + " (" + r.variant() + ")" : r.dataset();
            series.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        for (List<Row> list : series.values()) list.sort((a, b) -> Integer.compare(a.threads(), b.threads()));
        return series;
    }

    // ------------------------------------------------------------------ drawing

    static void draw(Canvas c, Map<String, List<Row>> series, String title, String yLabel,
                     boolean speedupMetric, Path out) throws IOException {
        c.background("#ffffff");
        int plotW = WIDTH - LEFT - RIGHT;
        int plotH = HEIGHT - TOP - BOTTOM;

        int maxThreads = 1;
        double maxValue = 0;
        for (List<Row> list : series.values()) {
            for (Row r : list) {
                maxThreads = Math.max(maxThreads, r.threads());
                maxValue = Math.max(maxValue, speedupMetric ? r.speedup() : r.medianMs());
            }
        }
        if (speedupMetric) maxValue = Math.max(maxValue, 1.0);
        double step = niceStep(maxValue);
        double yTop = Math.max(step, Math.ceil(maxValue / step) * step);

        // title and axis labels
        c.text(WIDTH / 2.0, 28, title, "#111111", 20, "middle", true);
        c.text(LEFT + plotW / 2.0, HEIGHT - 16, "threads", "#333333", 14, "middle", false);
        c.textRotated(20, TOP + plotH / 2.0, yLabel, "#333333", 14);

        // grid and y ticks
        for (double v = 0; v <= yTop + 1e-9; v += step) {
            double y = TOP + plotH - (v / yTop) * plotH;
            c.line(LEFT, y, LEFT + plotW, y, "#e6e6e6", 1, false);
            c.text(LEFT - 10, y + 4, format(v), "#444444", 12, "end", false);
        }

        // axes
        c.line(LEFT, TOP, LEFT, TOP + plotH, "#888888", 1.4, false);
        c.line(LEFT, TOP + plotH, LEFT + plotW, TOP + plotH, "#888888", 1.4, false);

        // x ticks, one per thread count present
        for (int t = 1; t <= maxThreads; t++) {
            double x = xFor(t, maxThreads, plotW);
            c.line(x, TOP + plotH, x, TOP + plotH + 5, "#888888", 1.2, false);
            c.text(x, TOP + plotH + 20, String.valueOf(t), "#444444", 12, "middle", false);
        }

        // the "no gain" reference for the speedup metric
        if (speedupMetric) {
            double y = TOP + plotH - (1.0 / yTop) * plotH;
            c.line(LEFT, y, LEFT + plotW, y, "#999999", 1.2, true);
            c.text(LEFT + plotW - 4, y - 6, "no gain", "#777777", 11, "end", false);
        }

        // series
        int index = 0;
        for (Map.Entry<String, List<Row>> e : series.entrySet()) {
            String color = PALETTE[index % PALETTE.length];
            List<Row> pts = e.getValue();
            double prevX = 0, prevY = 0;
            boolean first = true;
            for (Row r : pts) {
                double x = xFor(r.threads(), maxThreads, plotW);
                double v = speedupMetric ? r.speedup() : r.medianMs();
                double y = TOP + plotH - (Math.min(v, yTop) / yTop) * plotH;
                if (!first) c.line(prevX, prevY, x, y, color, 2.2, false);
                c.circle(x, y, 3.6, color);
                prevX = x;
                prevY = y;
                first = false;
            }
            index++;
        }

        // legend
        double lx = LEFT + plotW + 18;
        double ly = TOP + 6;
        index = 0;
        for (String name : series.keySet()) {
            String color = PALETTE[index % PALETTE.length];
            c.line(lx, ly - 4, lx + 22, ly - 4, color, 3, false);
            c.circle(lx + 11, ly - 4, 3.4, color);
            c.text(lx + 30, ly, name, "#222222", 12, "start", false);
            ly += 20;
            index++;
        }

        c.finish(out);
    }

    private static double xFor(int threads, int maxThreads, int plotW) {
        if (maxThreads <= 1) return LEFT + plotW / 2.0;
        return LEFT + ((threads - 1) / (double) (maxThreads - 1)) * plotW;
    }

    static double niceStep(double max) {
        double raw = max / 5.0;
        if (raw <= 0) return 1;
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        double norm = raw / mag;
        double mult = norm <= 1 ? 1 : norm <= 2 ? 2 : norm <= 5 ? 5 : 10;
        return mult * mag;
    }

    private static String format(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.ROOT, "%.1f", v);
    }

    // ------------------------------------------------------------------ canvases

    /** Minimal drawing surface, implemented over AWT and over SVG text. */
    interface Canvas {
        void background(String color);
        void line(double x1, double y1, double x2, double y2, String color, double width, boolean dashed);
        void circle(double x, double y, double radius, String color);
        void text(double x, double y, String s, String color, double size, String anchor, boolean bold);
        void textRotated(double x, double y, String s, String color, double size);
        void finish(Path out) throws IOException;
    }

    static final class AwtCanvas implements Canvas {
        private final BufferedImage image;
        private final Graphics2D g;

        AwtCanvas(int w, int h) {
            image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            g = image.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        }

        @Override public void background(String color) {
            g.setColor(Color.decode(color));
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
        }

        @Override public void line(double x1, double y1, double x2, double y2, String color, double width, boolean dashed) {
            g.setColor(Color.decode(color));
            if (dashed) {
                g.setStroke(new BasicStroke((float) width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                        10f, new float[] {6f, 6f}, 0f));
            } else {
                g.setStroke(new BasicStroke((float) width));
            }
            g.draw(new java.awt.geom.Line2D.Double(x1, y1, x2, y2));
        }

        @Override public void circle(double x, double y, double radius, String color) {
            g.setColor(Color.decode(color));
            g.fill(new java.awt.geom.Ellipse2D.Double(x - radius, y - radius, radius * 2, radius * 2));
        }

        @Override public void text(double x, double y, String s, String color, double size, String anchor, boolean bold) {
            g.setColor(Color.decode(color));
            g.setFont(new Font("SansSerif", bold ? Font.BOLD : Font.PLAIN, (int) Math.round(size)));
            int w = g.getFontMetrics().stringWidth(s);
            double dx = anchor.equals("middle") ? x - w / 2.0 : anchor.equals("end") ? x - w : x;
            g.drawString(s, (float) dx, (float) y);
        }

        @Override public void textRotated(double x, double y, String s, String color, double size) {
            java.awt.geom.AffineTransform old = g.getTransform();
            g.rotate(-Math.PI / 2, x, y);
            g.setColor(Color.decode(color));
            g.setFont(new Font("SansSerif", Font.PLAIN, (int) Math.round(size)));
            int w = g.getFontMetrics().stringWidth(s);
            g.drawString(s, (float) (x - w / 2.0), (float) y);
            g.setTransform(old);
        }

        @Override public void finish(Path out) throws IOException {
            g.dispose();
            Files.createDirectories(out.toAbsolutePath().getParent());
            ImageIO.write(image, "png", out.toFile());
        }
    }

    static final class SvgCanvas implements Canvas {
        private final StringBuilder svg = new StringBuilder();
        private final int w, h;

        SvgCanvas(int w, int h) {
            this.w = w;
            this.h = h;
        }

        @Override public void background(String color) {
            svg.append("<rect width=\"").append(w).append("\" height=\"").append(h)
               .append("\" fill=\"").append(color).append("\"/>\n");
        }

        @Override public void line(double x1, double y1, double x2, double y2, String color, double width, boolean dashed) {
            svg.append("<line x1=\"").append(n(x1)).append("\" y1=\"").append(n(y1))
               .append("\" x2=\"").append(n(x2)).append("\" y2=\"").append(n(y2))
               .append("\" stroke=\"").append(color).append("\" stroke-width=\"").append(n(width)).append('"');
            if (dashed) svg.append(" stroke-dasharray=\"6,6\"");
            svg.append("/>\n");
        }

        @Override public void circle(double x, double y, double radius, String color) {
            svg.append("<circle cx=\"").append(n(x)).append("\" cy=\"").append(n(y))
               .append("\" r=\"").append(n(radius)).append("\" fill=\"").append(color).append("\"/>\n");
        }

        @Override public void text(double x, double y, String s, String color, double size, String anchor, boolean bold) {
            svg.append("<text x=\"").append(n(x)).append("\" y=\"").append(n(y))
               .append("\" fill=\"").append(color).append("\" font-family=\"SansSerif\" font-size=\"")
               .append(n(size)).append('"');
            if (!anchor.equals("start")) {
                svg.append(" text-anchor=\"").append(anchor.equals("middle") ? "middle" : "end").append('"');
            }
            if (bold) svg.append(" font-weight=\"bold\"");
            svg.append('>').append(escape(s)).append("</text>\n");
        }

        @Override public void textRotated(double x, double y, String s, String color, double size) {
            svg.append("<text x=\"").append(n(x)).append("\" y=\"").append(n(y))
               .append("\" fill=\"").append(color).append("\" font-family=\"SansSerif\" font-size=\"")
               .append(n(size)).append("\" text-anchor=\"middle\" transform=\"rotate(-90 ")
               .append(n(x)).append(' ').append(n(y)).append(")\">")
               .append(escape(s)).append("</text>\n");
        }

        @Override public void finish(Path out) throws IOException {
            Files.createDirectories(out.toAbsolutePath().getParent());
            try (Writer writer = Files.newBufferedWriter(out)) {
                writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
                writer.write("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + w + "\" height=\"" + h
                        + "\" viewBox=\"0 0 " + w + " " + h + "\">\n");
                writer.write(svg.toString());
                writer.write("</svg>\n");
            }
        }

        private static String n(double v) {
            return String.format(Locale.ROOT, "%.2f", v);
        }

        private static String escape(String s) {
            return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}

