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

/** The LaTeX export: escaping, structure, and both the figure and standalone forms. */
class ScalingTexTest {

    @TempDir
    Path dir;

    private static final String CSV = String.join("\n",
            "dataset,n,m,variant,engine,threads,queries,repeats,median_ms,feasible,speedup",
            "494_bus-dag.txt,494,586,vertex,serial,1,50,3,10.000,2,1.000",
            "494_bus-dag.txt,494,586,vertex,parallel-4,4,50,3,3.100,2,3.226",
            "bcspwr10-dag.txt,5300,8271,edge,serial,1,50,3,20.000,0,1.000",
            "bcspwr10-dag.txt,5300,8271,edge,parallel-4,4,50,3,9.000,0,2.222",
            "");

    private Map<String, List<ScalingChart.Row>> series() throws IOException {
        Path p = dir.resolve("scaling.csv");
        Files.writeString(p, CSV);
        return ScalingChart.group(ScalingChart.readCsv(p), "both");
    }

    @Test
    void emitsAFigureWithInlineCoordinates() throws IOException {
        String tex = ScalingTex.render(series(), true, null, null, "fig:scaling", false, 2);
        assertTrue(tex.contains("\\begin{tikzpicture}"), "missing tikzpicture");
        assertTrue(tex.contains("\\begin{axis}["), "missing axis");
        assertTrue(tex.contains("\\usepackage{pgfplots}"), "should tell the reader what to include");
        assertTrue(tex.contains("\\addplot[thick, mark=*,"), "plot should carry an explicit colour and marker");
        assertTrue(tex.contains("coordinates {(1,1.000) (4,3.226)}"), "coordinates must be inline: " + tex);
        assertTrue(tex.contains("color={rgb,255:red,31;green,119;blue,180}"), "first series uses the palette colour");
        assertTrue(tex.contains("{1}"), "the no-gain reference line is missing");
        assertTrue(tex.contains("\\caption{"), "missing caption");
        assertTrue(tex.contains("\\label{fig:scaling}"), "missing label");
        assertTrue(tex.contains("\\end{figure}"), "figure must be closed");
        assertFalse(tex.contains("\\documentclass"), "figure mode must not be a standalone document");
    }

    @Test
    void escapesUnderscoresInLabels() throws IOException {
        String tex = ScalingTex.render(series(), true, null, null, "fig:scaling", false, 1);
        assertTrue(tex.contains("494\\_bus-dag.txt"), "underscores in dataset names must be escaped");
        assertFalse(tex.contains("494_bus-dag.txt"), "a bare underscore would break the build");
    }

    @Test
    void standaloneModeIsCompilableOnItsOwn() throws IOException {
        String tex = ScalingTex.render(series(), true, "My title", null, "fig:x", true, 1);
        assertTrue(tex.startsWith("%"), "starts with a generated-by comment");
        assertTrue(tex.contains("\\documentclass[tikz,border=4pt]{standalone}"));
        assertTrue(tex.contains("\\pgfplotsset{compat=1.16}"));
        assertTrue(tex.contains("My title"));
        assertTrue(tex.trim().endsWith("\\end{document}"));
        assertFalse(tex.contains("\\caption{"), "standalone output carries no caption");
    }

    @Test
    void millisecondMetricUsesTheOtherAxisAndNoReferenceLine() throws IOException {
        String tex = ScalingTex.render(series(), false, null, null, "fig:scaling", false, 1);
        assertTrue(tex.contains("median time (ms)"), "y label should switch to milliseconds");
        assertTrue(tex.contains("(1,10.000)"), "should plot the median column");
        assertFalse(tex.contains("{1};"), "no speedup reference line in the ms metric");
    }

    @Test
    void escapeCoversLatexSpecialCharacters() {
        assertEquals("a\\_b", ScalingTex.escape("a_b"));
        assertEquals("50\\%", ScalingTex.escape("50%"));
        assertEquals("x \\& y", ScalingTex.escape("x & y"));
        assertEquals("\\#1", ScalingTex.escape("#1"));
        assertEquals("\\$5", ScalingTex.escape("$5"));
        assertEquals("\\textbackslash{}n", ScalingTex.escape("\\n"));
        assertEquals("", ScalingTex.escape(null));
    }
}
