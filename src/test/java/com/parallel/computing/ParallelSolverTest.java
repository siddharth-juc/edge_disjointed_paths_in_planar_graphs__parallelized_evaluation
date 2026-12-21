package com.parallel.computing;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Preprocessed queries and the parallel driver must agree with the single-shot solver. */
class ParallelSolverTest {

    private static final int ITERS = Math.max(1, Integer.getInteger("iters", 1));

    @Test
    void preprocessedQueryMatchesSingleShotSolve() {
        Random rnd = new Random(11);
        for (int it = 0; it < 150 * ITERS; it++) {
            int n = 4 + rnd.nextInt(6);
            int[][] g = randomDag(rnd, n, 0.15 + 0.5 * rnd.nextDouble());
            Preprocessed pre = Preprocessed.of(n, g[0], g[1]);

            for (int q = 0; q < 6; q++) {
                int[] t = pickTerminals(rnd, n);
                boolean edge = ((it + q) & 1) == 0;
                TwoDisjointPaths.Result viaPre = pre.query(t[0], t[1], t[2], t[3], edge);
                TwoDisjointPaths.Result direct = TwoDisjointPaths.solve(n, g[0], g[1], t[0], t[1], t[2], t[3], edge);
                assertEquals(direct.feasible, viaPre.feasible, "feasibility must match the single-shot solver");
                if (viaPre.feasible) {
                    assertEquals(direct.straightPairing, viaPre.straightPairing, "pairing must match");
                    assertTrue(witnessValid(n, g, viaPre, t[0], t[1], t[2], t[3], edge), "invalid witness: " + viaPre);
                }
            }
        }
    }

    @Test
    void parallelMatchesSequential() {
        Random rnd = new Random(12);
        int n = 60;
        int[][] g = randomDag(rnd, n, 0.08);
        Preprocessed pre = Preprocessed.of(n, g[0], g[1]);

        int[][] queries = new int[80][];
        for (int i = 0; i < queries.length; i++) {
            queries[i] = pickTerminals(rnd, n);
        }

        for (boolean edge : new boolean[] {false, true}) {
            TwoDisjointPaths.Result[] sequential = ParallelSolver.solveAll(pre, queries, edge, 1);
            TwoDisjointPaths.Result[] parallel = ParallelSolver.solveAll(pre, queries, edge, 4);

            assertEquals(queries.length, parallel.length);
            for (int i = 0; i < queries.length; i++) {
                assertNotNull(parallel[i]);
                assertEquals(sequential[i].feasible, parallel[i].feasible, "query " + i + " disagrees");
                if (parallel[i].feasible) {
                    assertEquals(sequential[i].straightPairing, parallel[i].straightPairing, "query " + i + " pairing differs");
                    assertTrue(witnessValid(n, g, parallel[i], queries[i][0], queries[i][1], queries[i][2], queries[i][3], edge),
                            "invalid parallel witness for query " + i);
                }
            }
        }
    }

    @Test
    void repeatedParallelRunsAgree() {
        Random rnd = new Random(13);
        int n = 40;
        int[][] g = randomDag(rnd, n, 0.1);
        Preprocessed pre = Preprocessed.of(n, g[0], g[1]);
        int[][] queries = new int[40][];
        for (int i = 0; i < queries.length; i++) queries[i] = pickTerminals(rnd, n);

        TwoDisjointPaths.Result[] first = ParallelSolver.solveAll(pre, queries, false, 8);
        TwoDisjointPaths.Result[] second = ParallelSolver.solveAll(pre, queries, false, 8);
        for (int i = 0; i < queries.length; i++) {
            assertEquals(first[i].feasible, second[i].feasible);
            if (first[i].feasible) assertEquals(first[i].straightPairing, second[i].straightPairing);
        }
        assertTrue(pre.cachedSourcePairs() <= Preprocessed.MAX_CACHED_SOURCE_PAIRS, "cache must stay bounded");
    }

    @Test
    void decideAgreesWithQueryAndWithParallelBulk() {
        Random rnd = new Random(15);
        int n = 30;
        int[][] g = randomDag(rnd, n, 0.15);
        Preprocessed pre = Preprocessed.of(n, g[0], g[1]);

        int[][] queries = new int[60][];
        for (int i = 0; i < queries.length; i++) queries[i] = pickTerminals(rnd, n);

        for (boolean edge : new boolean[] {false, true}) {
            boolean[] sequential = ParallelSolver.decideAll(pre, queries, edge, 1);
            boolean[] parallel = ParallelSolver.decideAll(pre, queries, edge, 4);
            for (int i = 0; i < queries.length; i++) {
                int[] q = queries[i];
                boolean viaQuery = pre.query(q[0], q[1], q[2], q[3], edge).feasible;
                assertEquals(viaQuery, sequential[i], "decide and query disagree on query " + i);
                assertEquals(sequential[i], parallel[i], "parallel decide differs on query " + i);
            }
        }
    }

    @Test
    void serialAndParallelEnginesAgree() {
        Random rnd = new Random(16);
        int n = 40;
        int[][] g = randomDag(rnd, n, 0.12);
        Preprocessed pre = Preprocessed.of(n, g[0], g[1]);
        int[][] queries = new int[50][];
        for (int i = 0; i < queries.length; i++) queries[i] = pickTerminals(rnd, n);

        for (boolean edge : new boolean[] {false, true}) {
            boolean[] serial = new SerialEngine().decideAll(pre, queries, edge);
            for (int threads : new int[] {1, 2, 3, 4}) {
                boolean[] parallel = new ParallelEngine(threads).decideAll(pre, queries, edge);
                for (int i = 0; i < queries.length; i++) {
                    assertEquals(serial[i], parallel[i], "engine " + threads + " disagrees on query " + i);
                }
            }
            // solveAll must agree too, including the pairing
            TwoDisjointPaths.Result[] s = new SerialEngine().solveAll(pre, queries, edge);
            TwoDisjointPaths.Result[] p = new ParallelEngine(3).solveAll(pre, queries, edge);
            for (int i = 0; i < queries.length; i++) {
                assertEquals(s[i].feasible, p[i].feasible);
                if (s[i].feasible) assertEquals(s[i].straightPairing, p[i].straightPairing);
            }
        }
    }

    @Test
    void engineFactoryPicksSerialForOneThread() {
        assertTrue(ParallelSolver.engineFor(1) instanceof SerialEngine);
        assertTrue(ParallelSolver.engineFor(0) instanceof SerialEngine);
        assertTrue(ParallelSolver.engineFor(4) instanceof ParallelEngine);
        assertEquals("parallel-4", ParallelSolver.engineFor(4).name());
    }

    @Test
    void syntheticGeneratorsProduceAcyclicGraphs() {
        for (Dataset d : new Dataset[] {
                SyntheticGraphs.grid(20),
                SyntheticGraphs.citation(500, 4, 7),
                SyntheticGraphs.layered(2_000, 8_000, 10, 7)}) {
            assertTrue(d.edgeCount() > 0, d.name + " produced no edges");
            assertTrue(d.isAcyclic(), d.name + " must be acyclic by construction");
        }
    }

    @Test
    void emptyQueryListYieldsEmptyResult() {
        int[][] g = {{0, 1}, {2, 3}};
        Preprocessed pre = Preprocessed.of(4, g[0], g[1]);
        assertEquals(0, ParallelSolver.solveAll(pre, new int[0][], false, 2).length);
    }

    @Test
    void malformedQueryIsRejected() {
        int[][] g = {{0, 1}, {2, 3}};
        Preprocessed pre = Preprocessed.of(4, g[0], g[1]);
        assertThrows(IllegalArgumentException.class,
                () -> ParallelSolver.solveAll(pre, new int[][] {{0, 1}}, false, 2));
    }

    @Test
    void outOfRangeVertexIsRejected() {
        int[][] g = {{0, 1}, {2, 3}};
        Preprocessed pre = Preprocessed.of(4, g[0], g[1]);
        assertThrows(IllegalArgumentException.class, () -> pre.query(0, 1, 2, 99, false));
    }

    @Test
    void threadCountHelpersAreSane() {
        assertTrue(ParallelSolver.defaultThreads() >= 1);
        assertTrue(ParallelSolver.performanceThreads() >= 1);
        assertTrue(ParallelSolver.performanceThreads() <= ParallelSolver.defaultThreads());
        // on a 4P + 4E machine (8 logical cores) the performance pool is half the cores
        if (ParallelSolver.defaultThreads() == 8) assertEquals(4, ParallelSolver.performanceThreads());
    }

    @Test
    void cacheClearsWhenFull() {
        Random rnd = new Random(14);
        int n = 20;
        int[][] g = randomDag(rnd, n, 0.2);
        Preprocessed pre = Preprocessed.of(n, g[0], g[1]);
        for (int i = 0; i < 40; i++) {
            int[] t = pickTerminals(rnd, n);
            pre.query(t[0], t[1], t[2], t[3], false);
        }
        assertTrue(pre.cachedSourcePairs() <= Preprocessed.MAX_CACHED_SOURCE_PAIRS);
        assertFalse(pre.cachedSourcePairs() < 0);
    }

    // ------------------------------------------------------------------ helpers

    private static boolean witnessValid(int n, int[][] g, TwoDisjointPaths.Result r,
                                        int s1, int s2, int t1, int t2, boolean edgeDisjoint) {
        int[] a = r.path1, b = r.path2;
        if (a == null || b == null || a.length < 2 || b.length < 2) return false;
        Graph gr = Graph.fromEdges(n, g[0], g[1]);
        if (!isWalk(gr, a) || !isWalk(gr, b)) return false;
        boolean sourcesOk = (a[0] == s1 && b[0] == s2) || (a[0] == s2 && b[0] == s1);
        boolean sinksOk = (a[a.length - 1] == t1 && b[b.length - 1] == t2)
                || (a[a.length - 1] == t2 && b[b.length - 1] == t1);
        if (!sourcesOk || !sinksOk) return false;
        return edgeDisjoint ? BruteForce.edgesDisjoint(a, b) : BruteForce.verticesDisjoint(a, b);
    }

    private static boolean isWalk(Graph g, int[] p) {
        for (int i = 0; i + 1 < p.length; i++) {
            boolean found = false;
            for (int e = g.head[p[i]]; e != -1; e = g.nxt[e]) {
                if (g.to[e] == p[i + 1]) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    private static int[][] randomDag(Random rnd, int n, double p) {
        int[] perm = new int[n];
        for (int i = 0; i < n; i++) perm[i] = i;
        for (int i = n - 1; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            int tmp = perm[i]; perm[i] = perm[j]; perm[j] = tmp;
        }
        List<Integer> us = new ArrayList<>(), vs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (rnd.nextDouble() < p) { us.add(perm[i]); vs.add(perm[j]); }
            }
        }
        int[] eu = new int[us.size()], ev = new int[vs.size()];
        for (int i = 0; i < eu.length; i++) { eu[i] = us.get(i); ev[i] = vs.get(i); }
        return new int[][] {eu, ev};
    }

    private static int[] pickTerminals(Random rnd, int n) {
        int[] idx = new int[4];
        boolean[] used = new boolean[n];
        int got = 0;
        while (got < 4) {
            int v = rnd.nextInt(n);
            if (!used[v]) { used[v] = true; idx[got++] = v; }
        }
        return idx;
    }
}
