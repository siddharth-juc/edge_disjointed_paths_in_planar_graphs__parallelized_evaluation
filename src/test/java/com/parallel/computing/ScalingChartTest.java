package com.parallel.computing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;

import java.nio.file.Files;
import java.nio.file.Path;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The chart reads the benchmark CSV and writes both a PNG and an SVG. */
class ScalingChartTest {

    @TempDir
    Path dir;

    private static final String CSV = String.join("\n",
            "dataset,n,m,variant,engine,threads,queries,repeats,median_ms,feasible,speedup",
            "alpha.txt,100,200,vertex,serial,1,50,3,10.000,2,1.000",
            "alpha.txt,100,200,vertex,parallel-2,2,50,3,5.500,2,1.818",
            "alpha.txt,100,200,vertex,parallel-4,4,50,3,3.100,2,3.226",
            "beta.txt,200,400,vertex,serial,1,50,3,20.000,0,1.000",
            "beta.txt,200,400,vertex,parallel-4,4,50,3,9.000,0,2.222",
            "");

    private Path csv() throws IOException {
        Path p = dir.resolve("scaling.csv");
        Files.writeString(p, CSV);
        return p;
    }

    @Test
    void readsRowsAndGroupsThemIntoSeries() throws IOException {
        List<ScalingChart.Row> rows = ScalingChart.readCsv(csv());
        assertEquals(5, rows.size());
        assertEquals("alpha.txt", rows.get(0).dataset());
        assertEquals(1, rows.get(0).threads());
        assertEquals(1.818, rows.get(1).speedup(), 1e-6);

        Map<String, List<ScalingChart.Row>> series = ScalingChart.group(rows, "both");
        assertEquals(2, series.size());
        assertEquals(3, series.get("alpha.txt (vertex)").size());
        assertEquals(2, series.get("beta.txt (vertex)").size());

        Map<String, List<ScalingChart.Row>> vertexOnly = ScalingChart.group(rows, "vertex");
        assertEquals(2, vertexOnly.size());
        assertEquals(0, ScalingChart.group(rows, "edge").size(), "no edge rows in the fixture");
    }

    @Test
    void writesPngAndSvgWithTheExpectedContent() throws IOException {
        Path csv = csv();
        Path png = dir.resolve("out/scaling.png");
        Path svg = dir.resolve("out/scaling.svg");

        List<ScalingChart.Row> rows = ScalingChart.readCsv(csv);
        Map<String, List<ScalingChart.Row>> series = ScalingChart.group(rows, "both");
        ScalingChart.draw(new ScalingChart.AwtCanvas(960, 580), series,
                "Speedup against one thread", "speedup (x)", true, png);
        ScalingChart.draw(new ScalingChart.SvgCanvas(960, 580), series,
                "Speedup against one thread", "speedup (x)", true, svg);

        assertTrue(Files.size(png) > 1000, "PNG should hold a real image");
        byte[] magic = Files.readAllBytes(png);
        assertEquals((byte) 0x89, magic[0]);
        assertEquals('P', (char) magic[1]);
        assertEquals('N', (char) magic[2]);
        assertEquals('G', (char) magic[3]);

        String vector = Files.readString(svg);
        assertTrue(vector.startsWith("<?xml"), "SVG should start with an XML declaration");
        assertTrue(vector.contains("<svg"), "SVG element missing");
        assertTrue(vector.contains("Speedup against one thread"), "title missing");
        assertTrue(vector.contains("alpha.txt (vertex)"), "legend label missing");
        assertTrue(vector.contains("no gain"), "reference line label missing");
        assertTrue(vector.contains("<circle"), "series markers missing");
        assertFalse(vector.contains("NaN"), "no coordinate should be NaN");
    }

    @Test
    void niceStepRoundsToReadableValues() {
        assertEquals(1, ScalingChart.niceStep(3.0), 1e-9);
        assertEquals(2, ScalingChart.niceStep(9.0), 1e-9);
        assertEquals(5, ScalingChart.niceStep(21.0), 1e-9);
        assertEquals(10, ScalingChart.niceStep(48.0), 1e-9);
        assertTrue(ScalingChart.niceStep(0) > 0, "zero input must not produce a zero step");
    }

    @Test
    void malformedRowsAreSkippedNotFatal() throws IOException {
        Path p = dir.resolve("broken.csv");
        Files.writeString(p, String.join("\n",
                "dataset,n,m,variant,engine,threads,queries,repeats,median_ms,feasible,speedup",
                "alpha.txt,100,200,vertex,serial,1,50,3,10.000,2,1.000",
                "this,row,is,short",
                ""));
        List<ScalingChart.Row> rows = ScalingChart.readCsv(p);
        assertEquals(1, rows.size());
    }
}

