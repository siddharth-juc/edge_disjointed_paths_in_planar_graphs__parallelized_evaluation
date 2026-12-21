package com.parallel.computing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Two disjoint paths in a DAG, following Tholey (TCS 465, 2012), Theorem 7.
 *
 * <p>This class is the convenience facade: {@link #solve} preprocesses the graph and answers a single
 * query. To answer many queries on the same graph, build a {@link Preprocessed} once and call
 * {@link Preprocessed#query} — or use {@link ParallelSolver} to spread them over cores.
 *
 * <p>Scope: the <em>tuple</em> question of the paper — whether the two sources can be joined to the two
 * sinks by disjoint paths in <em>some</em> assignment — plus witness extraction for that assignment.
 * The prescribed s1-t1 / s2-t2 decision is Section 4 of the paper, which is not implemented.
 */
public final class TwoDisjointPaths {

    /** Outcome of a query. */
    public static final class Result {
        public final boolean feasible;
        /** True when the witness pairs s1 with t1 and s2 with t2; false when it is crossed. */
        public final boolean straightPairing;
        public final int[] path1;
        public final int[] path2;

        Result(boolean feasible, boolean straightPairing, int[] path1, int[] path2) {
            this.feasible = feasible;
            this.straightPairing = straightPairing;
            this.path1 = path1;
            this.path2 = path2;
        }

        static Result infeasible() { return new Result(false, false, null, null); }

        @Override public String toString() {
            if (!feasible) return "infeasible";
            return (straightPairing ? "s1->t1, s2->t2 " : "s1->t2, s2->t1 ")
                    + Arrays.toString(path1) + " | " + Arrays.toString(path2);
        }
    }

    private static final Log.Logger LOG = Log.of(TwoDisjointPaths.class);
    private static final int BIG = 1 << 20;

    private TwoDisjointPaths() {}

    /**
     * Single-query entry point: preprocesses the graph, then answers.
     *
     * @param n            number of vertices, ids 0..n-1
     * @param eu,ev        directed edges; the graph must be acyclic
     * @param s1,s2        sources
     * @param t1,t2        sinks
     * @param edgeDisjoint true for the edge-disjoint variant, false for vertex-disjoint
     */
    public static Result solve(int n, int[] eu, int[] ev, int s1, int s2, int t1, int t2, boolean edgeDisjoint) {
        return Preprocessed.of(n, eu, ev).query(s1, s2, t1, t2, edgeDisjoint);
    }

    static void requireDistinctTerminals(int s1, int s2, int t1, int t2) {
        if (s1 == s2 || t1 == t2 || s1 == t1 || s1 == t2 || s2 == t1 || s2 == t2) {
            throw new IllegalArgumentException("the four terminals must be pairwise distinct");
        }
    }

    /**
     * Extracts the witness with two units of flow through a node-split network.
     * {@code alive} may be null, in which case every vertex is used.
     */
    static Result witness(int n, Graph g, boolean[] alive, int s1, int s2, int t1, int t2, boolean edgeDisjoint) {
        int r = n;
        int nodes = 2 * (n + 1) + 1;
        int sink = 2 * (n + 1);
        MaxFlow mf = new MaxFlow(nodes, n + 1 + g.edgeCount() + 6);

        for (int v = 0; v <= n; v++) {
            if (v != r && alive != null && !alive[v]) continue;
            int c = (v == r) ? BIG : (edgeDisjoint ? BIG : 1);
            mf.addEdge(in(v), out(v), c);
        }
        for (int u = 0; u < n; u++) {
            if (alive != null && !alive[u]) continue;
            for (int e = g.head[u]; e != -1; e = g.nxt[e]) {
                int v = g.to[e];
                if (alive != null && !alive[v]) continue;
                mf.addEdge(out(u), in(v), edgeDisjoint ? 1 : BIG);
            }
        }
        mf.addEdge(out(r), in(s1), edgeDisjoint ? 1 : BIG);
        mf.addEdge(out(r), in(s2), edgeDisjoint ? 1 : BIG);
        mf.addEdge(out(t1), sink, 1);
        mf.addEdge(out(t2), sink, 1);

        int src = in(r);
        int flow = mf.maxFlow(src, sink);
        if (flow < 2) {
            throw new IllegalStateException("decision said feasible but flow is " + flow
                    + "; the criterion and the witness disagree");
        }

        List<Integer> a = extract(mf, src, sink, nodes);
        List<Integer> b = extract(mf, src, sink, nodes);
        if (a == null || b == null) throw new IllegalStateException("could not decompose the flow");

        int[] pa = toVertices(a, sink);
        int[] pb = toVertices(b, sink);
        // the pairing is straight when s1 reaches t1 and s2 reaches t2; read it off both ends
        int lastA = pa[pa.length - 1];
        boolean straight = (pa[0] == s1 && lastA == t1) || (pa[0] == s2 && lastA == t2);
        LOG.debug("witness (%s): %s | %s", straight ? "straight" : "crossed",
                Arrays.toString(pa), Arrays.toString(pb));
        return new Result(true, straight, pa, pb);
    }

    private static int in(int v) { return 2 * v; }
    private static int out(int v) { return 2 * v + 1; }

    /** Finds one source-to-sink path carrying flow, then removes its unit of flow. */
    private static List<Integer> extract(MaxFlow mf, int src, int sink, int nodeCount) {
        int[] parEdge = new int[nodeCount];
        Arrays.fill(parEdge, -2);
        int[] stack = new int[nodeCount];
        int top = 0;
        stack[top++] = src;
        parEdge[src] = -1;
        boolean found = false;
        while (top > 0) {
            int u = stack[--top];
            if (u == sink) { found = true; break; }
            for (int e = mf.headOf(u); e != -1; e = mf.nextOf(e)) {
                int v = mf.toOf(e);
                if (mf.flowOf(e) > 0 && parEdge[v] == -2) {
                    parEdge[v] = e;
                    stack[top++] = v;
                }
            }
        }
        if (!found) return null;

        List<Integer> rev = new ArrayList<>();
        int cur = sink;
        while (cur != src) {
            int e = parEdge[cur];
            if (e < 0) return null;
            rev.add(cur);
            mf.removeOneUnit(e);
            cur = mf.toOf(e ^ 1);
        }
        rev.add(src);
        List<Integer> path = new ArrayList<>(rev.size());
        for (int i = rev.size() - 1; i >= 0; i--) path.add(rev.get(i));
        return path;
    }

    /** Maps a node-split path to vertex ids, dropping the root, the sink and duplicated in/out nodes. */
    private static int[] toVertices(List<Integer> nodes, int sink) {
        List<Integer> vs = new ArrayList<>();
        for (int node : nodes) {
            if (node == sink) continue;
            if ((node & 1) == 0) { // "in" node carries the vertex id
                int v = node >>> 1;
                if (vs.isEmpty() || vs.get(vs.size() - 1) != v) vs.add(v);
            }
        }
        if (!vs.isEmpty()) vs.remove(0); // drop the root
        int[] res = new int[vs.size()];
        for (int i = 0; i < res.length; i++) res[i] = vs.get(i);
        return res;
    }
}
