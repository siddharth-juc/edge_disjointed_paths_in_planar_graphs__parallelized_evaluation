package com.parallel.computing;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import java.nio.charset.StandardCharsets;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Differential tests: every structural claim of Tholey (TCS 465, 2012), Theorem 7 is checked
 * against a brute-force oracle on small DAGs.
 *
 * <p>Raise the sample count with {@code mvn test -Diters=50}.
 */
class TwoDisjointPathsTest {

    private static final int ITERS = Math.max(1, Integer.getInteger("iters", 1));

    // ------------------------------------------------------------------ dominators

    @Test
    void dominatorTreeMatchesBruteForce() {
        Random rnd = new Random(1);
        for (int it = 0; it < 800 * ITERS; it++) {
            int n = 2 + rnd.nextInt(7);
            int[][] g = randomDag(rnd, n, 0.2 + 0.6 * rnd.nextDouble());
            Graph gr = Graph.fromEdges(n, g[0], g[1]);
            int[] topo = gr.topoSort();
            boolean[] all = new boolean[n];
            java.util.Arrays.fill(all, true);
            int root = topo[0];

            DominatorTree dt = new DominatorTree(gr, root, all, topo);

            boolean[] reach = new boolean[n];
            gr.markReachable(root, reach);
            BitSet[] dom = bruteDominators(gr, root, topo, n, reach);

            for (int v = 0; v < n; v++) {
                final int vv = v;
                final int expected = reach[v] ? expectedIdom(dom, v) : -1;
                final int actual = dt.idom[v];
                assertTrue(expected == actual,
                        () -> "idom(" + vv + "): expected " + expected + " but was " + actual
                                + " for " + describe(n, g, -1, -1, -1, -1));
            }
        }
    }

    private static BitSet[] bruteDominators(Graph g, int root, int[] topo, int n, boolean[] reach) {
        BitSet[] dom = new BitSet[n];
        for (int v : topo) {
            if (v == root) {
                dom[v] = new BitSet(n);
                dom[v].set(v);
                continue;
            }
            BitSet acc = null;
            for (int e = g.rhead[v]; e != -1; e = g.rnxt[e]) {
                int u = g.rto[e];
                if (!reach[u] || dom[u] == null) continue;
                if (acc == null) acc = (BitSet) dom[u].clone();
                else acc.and(dom[u]);
            }
            if (acc == null) continue;
            acc.set(v);
            dom[v] = acc;
        }
        return dom;
    }

    private static int expectedIdom(BitSet[] dom, int v) {
        if (dom[v] == null) return -1;
        int best = -1, bestSize = -1;
        for (int u = dom[v].nextSetBit(0); u >= 0; u = dom[v].nextSetBit(u + 1)) {
            if (u == v) continue;
            int size = dom[u] == null ? -1 : dom[u].cardinality();
            if (size > bestSize) { bestSize = size; best = u; }
        }
        return best;
    }

    // ------------------------------------------------------------------ decisions

    @Test
    void vertexDisjointMatchesBruteForce() {
        Random rnd = new Random(2);
        for (int it = 0; it < 1200 * ITERS; it++) {
            int n = 4 + rnd.nextInt(5);
            int[][] g = randomDag(rnd, n, 0.15 + 0.45 * rnd.nextDouble());
            int[] t = pickTerminals(rnd, n);
            Graph gr = Graph.fromEdges(n, g[0], g[1]);

            Boolean expected = BruteForce.feasibleSomePairing(gr, t[0], t[1], t[2], t[3], n, false);
            if (expected == null) continue; // enumeration cap reached

            TwoDisjointPaths.Result res = TwoDisjointPaths.solve(n, g[0], g[1], t[0], t[1], t[2], t[3], false);
            String ctx = describe(n, g, t[0], t[1], t[2], t[3]);
            assertTrue(res.feasible == expected, () -> "decision: expected " + expected + " but was " + res.feasible + " for " + ctx);
            if (res.feasible) {
                assertTrue(witnessValid(gr, res, t[0], t[1], t[2], t[3], false), () -> "invalid witness " + res + " for " + ctx);
            }
        }
    }

    @Test
    void edgeDisjointMatchesBruteForce() {
        Random rnd = new Random(3);
        for (int it = 0; it < 1200 * ITERS; it++) {
            int n = 4 + rnd.nextInt(5);
            int[][] g = randomDag(rnd, n, 0.15 + 0.45 * rnd.nextDouble());
            int[] t = pickTerminals(rnd, n);
            Graph gr = Graph.fromEdges(n, g[0], g[1]);

            Boolean expected = BruteForce.feasibleSomePairing(gr, t[0], t[1], t[2], t[3], n, true);
            if (expected == null) continue;

            TwoDisjointPaths.Result res = TwoDisjointPaths.solve(n, g[0], g[1], t[0], t[1], t[2], t[3], true);
            String ctx = describe(n, g, t[0], t[1], t[2], t[3]);
            assertTrue(res.feasible == expected, () -> "decision: expected " + expected + " but was " + res.feasible + " for " + ctx);
            if (res.feasible) {
                assertTrue(witnessValid(gr, res, t[0], t[1], t[2], t[3], true), () -> "invalid witness " + res + " for " + ctx);
            }
        }
    }

    // ------------------------------------------------------------------ hand-built cases

    @Test
    void crossedPairingIsReportedAsCrossed() {
        // s1 -> t2 and s2 -> t1 only
        TwoDisjointPaths.Result r = TwoDisjointPaths.solve(4, new int[] {0, 1}, new int[] {3, 2}, 0, 1, 2, 3, false);
        assertTrue(r.feasible, "the crossed pairing is feasible");
        assertFalse(r.straightPairing, "the witness should be crossed");
    }

    @Test
    void forcedSharedVertexBlocksVertexButNotEdgeDisjoint() {
        // 0->4, 1->4, 4->2, 4->3 : both routes must pass through 4
        int[] eu = {0, 1, 4, 4};
        int[] ev = {4, 4, 2, 3};
        assertFalse(TwoDisjointPaths.solve(5, eu, ev, 0, 1, 2, 3, false).feasible, "vertex-disjoint should fail");
        assertTrue(TwoDisjointPaths.solve(5, eu, ev, 0, 1, 2, 3, true).feasible, "edge-disjoint should succeed");
    }

    @Test
    void unreachableSinkIsRejected() {
        TwoDisjointPaths.Result r = TwoDisjointPaths.solve(5, new int[] {0, 1}, new int[] {2, 3}, 0, 1, 2, 4, false);
        assertFalse(r.feasible, "vertex 4 has no edges and must be rejected");
    }

    @Test
    void nonDistinctTerminalsThrow() {
        IllegalArgumentException ex = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> TwoDisjointPaths.solve(4, new int[] {0}, new int[] {1}, 0, 0, 2, 3, false));
        assertTrue(ex.getMessage().contains("pairwise distinct"));
    }

    @Test
    void cyclicInputThrows() {
        IllegalArgumentException ex = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> TwoDisjointPaths.solve(4, new int[] {0, 2, 0}, new int[] {2, 0, 3}, 0, 1, 2, 3, false));
        assertTrue(ex.getMessage().contains("acyclic"));
    }

    // ------------------------------------------------------------------ logging

    @Test
    void traceLevelEmitsLogLinesAndOffSilencesThem() {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        Log.Level previous = Log.getLevel();
        try {
            Log.setStream(new PrintStream(buf, true, StandardCharsets.UTF_8));
            Log.setLevel(Log.Level.TRACE);
            TwoDisjointPaths.solve(4, new int[] {0, 1}, new int[] {3, 2}, 0, 1, 2, 3, false);
            String trace = buf.toString(StandardCharsets.UTF_8);
            assertTrue(trace.contains("TRACE"), "trace lines expected, got: " + trace);
            assertTrue(trace.contains("TwoDisjointPaths"), "logger name expected in: " + trace);
            assertTrue(trace.contains("decision: feasible=true"), "decision line expected in: " + trace);

            Log.setLevel(Log.Level.OFF);
            buf.reset();
            TwoDisjointPaths.solve(4, new int[] {0, 1}, new int[] {3, 2}, 0, 1, 2, 3, false);
            assertEquals(0, buf.size(), "OFF must silence every level");
        } finally {
            Log.setLevel(previous);
            Log.setStream(null);
        }
    }

    @Test
    void levelParsingAcceptsNamesAndFallsBackToInfo() {
        assertEquals(Log.Level.TRACE, Log.parse("trace"));
        assertEquals(Log.Level.TRACE, Log.parse("FINEST"));
        assertEquals(Log.Level.DEBUG, Log.parse(" Debug "));
        assertEquals(Log.Level.WARN, Log.parse("WARNING"));
        assertEquals(Log.Level.OFF, Log.parse("off"));
        assertEquals(Log.Level.INFO, Log.parse("nonsense"));
        assertEquals(Log.Level.INFO, Log.parse(null));
    }

    // ------------------------------------------------------------------ scale

    @Test
    void largeRandomDagProducesValidWitnesses() {
        Random rnd = new Random(4);
        int n = 2000;
        int[][] g = randomDag(rnd, n, 0.002);
        Graph gr = Graph.fromEdges(n, g[0], g[1]);
        for (int it = 0; it < 15 * ITERS; it++) {
            int[] t = pickTerminals(rnd, n);
            boolean edge = it % 2 == 0;
            TwoDisjointPaths.Result res = TwoDisjointPaths.solve(n, g[0], g[1], t[0], t[1], t[2], t[3], edge);
            if (res.feasible) {
                assertTrue(witnessValid(gr, res, t[0], t[1], t[2], t[3], edge), "invalid witness at n=2000");
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static boolean witnessValid(Graph g, TwoDisjointPaths.Result r,
                                        int s1, int s2, int t1, int t2, boolean edgeDisjoint) {
        int[] a = r.path1, b = r.path2;
        if (a == null || b == null || a.length < 2 || b.length < 2) return false;
        if (!isWalk(g, a) || !isWalk(g, b)) return false;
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

    private static String describe(int n, int[][] g, int s1, int s2, int t1, int t2) {
        StringBuilder sb = new StringBuilder("n=" + n);
        if (s1 >= 0) sb.append(" s1=").append(s1).append(" s2=").append(s2).append(" t1=").append(t1).append(" t2=").append(t2);
        sb.append(" edges=");
        for (int i = 0; i < g[0].length; i++) sb.append(g[0][i]).append("->").append(g[1][i]).append(' ');
        return sb.toString();
    }
}
