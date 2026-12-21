package com.parallel.computing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Readers, the acyclic conversion and the round trip through the canonical format. */
class DatasetIOTest {

    @TempDir
    Path dir;

    private Path write(String name, String... lines) throws IOException {
        Path p = dir.resolve(name);
        Files.write(p, java.util.List.of(lines));
        return p;
    }

    @Test
    void readsEdgeListFormat() throws IOException {
        Path p = write("g.txt", "# comment", "4 3", "0 1", "1 2", "2 3");
        Dataset d = DatasetIO.loadEdgeList(p);
        assertEquals(4, d.n);
        assertEquals(3, d.edgeCount());
        assertEquals(1, d.eu[1]);
        assertEquals(3, d.ev[2]);
        assertTrue(d.isAcyclic());
    }

    @Test
    void edgeListRejectsEmptyFileAndBadVertices() throws IOException {
        Path empty = write("bad1.txt", "# only a comment");
        assertThrows(IOException.class, () -> DatasetIO.loadEdgeList(empty), "no header means no vertex count");

        Path outOfRange = write("bad2.txt", "3 1", "0 5");
        assertThrows(IllegalArgumentException.class, () -> DatasetIO.loadEdgeList(outOfRange));

        // a header claiming zero vertices turns the next line into an out-of-range edge
        Path zeroHeader = write("bad3.txt", "0 1", "1 2");
        assertThrows(IllegalArgumentException.class, () -> DatasetIO.loadEdgeList(zeroHeader));
    }

    @Test
    void readsPatternSymmetricMatrixMarketAndSkipsTheSizeLine() throws IOException {
        // size line is "3 3 2"; a naive reader would treat it as an edge (2,2)
        Path p = write("m.mtx",
                "%%MatrixMarket matrix coordinate pattern symmetric",
                "% a comment",
                "3 3 2",
                "1 2",
                "2 3");
        Dataset d = DatasetIO.loadMatrixMarket(p);
        assertEquals(3, d.n);
        assertEquals(4, d.edgeCount(), "symmetric entries must be expanded both ways");
        for (int i = 0; i < d.edgeCount(); i++) {
            assertFalse(d.eu[i] == 2 && d.ev[i] == 2, "the size line must not become a self-loop");
        }
    }

    @Test
    void readsGeneralRealMatrixMarketWithoutExpanding() throws IOException {
        Path p = write("g.mtx",
                "%%MatrixMarket matrix coordinate real general",
                "4 4 3",
                "1 2 1.5",
                "2 3 2.0",
                "3 4 0.25");
        Dataset d = DatasetIO.loadMatrixMarket(p);
        assertEquals(4, d.n);
        assertEquals(3, d.edgeCount());
        assertEquals(0, d.eu[0]);
        assertEquals(1, d.ev[0]);
    }

    @Test
    void readsSnapStyleOneIndexedInput() throws IOException {
        Path p = write("snap.txt", "# Directed graph", "# Nodes: 3 Edges: 2", "1 2", "2 3");
        Dataset d = DatasetIO.loadSnap(p, true);
        assertEquals(3, d.n);
        assertEquals(2, d.edgeCount());
        assertEquals(0, d.eu[0]);
        assertEquals(2, d.ev[1]);
        assertTrue(d.isAcyclic());
    }

    @Test
    void readsBifAndProducesParentToChildEdges() throws IOException {
        Path p = write("bn.bif",
                "network \"t\" { }",
                "variable A { type discrete [ 2 ] { a0, a1 }; }",
                "variable B { type discrete [ 2 ] { b0, b1 }; }",
                "variable C { type discrete [ 2 ] { c0, c1 }; }",
                "probability ( A ) { table 0.5, 0.5; }",
                "probability ( B | A ) { (a0) 0.5, 0.5; (a1) 0.5, 0.5; }",
                "probability ( C | A, B ) { (a0, b0) 0.5, 0.5; }");
        Dataset d = DatasetIO.loadBif(p);
        assertEquals(3, d.n);
        assertEquals(3, d.edgeCount(), "A->B, A->C, B->C");
        assertTrue(d.isAcyclic());
    }

    @Test
    void acyclicDropsBackEdgesAndLeavesAValidDag() throws IOException {
        // 0->1->2 plus 2->0, which must be dropped
        Path p = write("cyc.txt", "3 3", "0 1", "1 2", "2 0");
        Dataset d = DatasetIO.loadEdgeList(p);
        assertFalse(d.isAcyclic(), "input should contain a cycle");

        Dataset dag = d.acyclic();
        assertTrue(dag.isAcyclic());
        assertEquals(1, dag.droppedBackEdges);
        assertEquals(2, dag.edgeCount());
        dag.toPreprocessed(); // must not throw
    }

    @Test
    void acyclicKeepsOneDirectionOfEveryUndirectedPair() throws IOException {
        // a triangle, both directions
        Path p = write("tri.txt", "3 6", "0 1", "1 0", "1 2", "2 1", "0 2", "2 0");
        Dataset dag = DatasetIO.loadEdgeList(p).acyclic();
        assertEquals(3, dag.edgeCount(), "a triangle becomes a path of 3 edges");
        assertTrue(dag.isAcyclic());
    }

    @Test
    void roundTripsThroughTheCanonicalFormat() throws IOException {
        Dataset original = DatasetIO.loadEdgeList(write("src.txt", "5 4", "0 1", "1 2", "2 3", "3 4"));
        Path out = dir.resolve("nested/out.txt");
        original.write(out);

        Dataset reloaded = DatasetIO.loadEdgeList(out);
        assertEquals(original.n, reloaded.n);
        assertEquals(original.edgeCount(), reloaded.edgeCount());
        for (int i = 0; i < original.edgeCount(); i++) {
            assertEquals(original.eu[i], reloaded.eu[i]);
            assertEquals(original.ev[i], reloaded.ev[i]);
        }
    }

    @Test
    void loadDispatchesOnExtension() throws IOException {
        Path mtx = write("x.mtx", "%%MatrixMarket matrix coordinate pattern general", "2 2 1", "1 2");
        assertEquals(1, DatasetIO.load(mtx).edgeCount());

        Path txt = write("y.txt", "2 1", "0 1");
        assertEquals(1, DatasetIO.load(txt).edgeCount());
    }
}
