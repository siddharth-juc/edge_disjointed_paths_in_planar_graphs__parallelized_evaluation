package com.parallel.computing;

import java.util.Arrays;

/** Directed graph in compressed-sparse-row form, with reverse adjacency and degrees. */
public final class Graph {

    private static final Log.Logger LOG = Log.of(Graph.class);

    public final int n;
    public final int[] head, to, nxt;
    public final int[] rhead, rto, rnxt;
    public final int[] indeg, outdeg;
    private final int m;

    private Graph(int n, int m) {
        this.n = n;
        this.m = m;
        head = new int[n]; Arrays.fill(head, -1);
        to = new int[m]; nxt = new int[m];
        rhead = new int[n]; Arrays.fill(rhead, -1);
        rto = new int[m]; rnxt = new int[m];
        indeg = new int[n];
        outdeg = new int[n];
    }

    public static Graph fromEdges(int n, int[] eu, int[] ev) {
        Graph g = new Graph(n, eu.length);
        int k = 0;
        for (int i = 0; i < eu.length; i++) {
            int u = eu[i], v = ev[i];
            if (u < 0 || u >= n || v < 0 || v >= n) throw new IllegalArgumentException("vertex out of range");
            g.to[k] = v; g.nxt[k] = g.head[u]; g.head[u] = k;
            g.rto[k] = u; g.rnxt[k] = g.rhead[v]; g.rhead[v] = k;
            g.outdeg[u]++; g.indeg[v]++;
            k++;
        }
        return g;
    }

    public int edgeCount() { return m; }

    /** Kahn topological order, or null if the graph has a cycle. */
    public int[] topoSort() {
        LOG.trace("topoSort over n=%d, m=%d", n, m);
        int[] deg = indeg.clone();
        int[] q = new int[n];
        int qh = 0, qt = 0;
        for (int v = 0; v < n; v++) if (deg[v] == 0) q[qt++] = v;
        int seen = 0;
        while (qh < qt) {
            int u = q[qh++];
            seen++;
            for (int e = head[u]; e != -1; e = nxt[e]) {
                int v = to[e];
                if (--deg[v] == 0) q[qt++] = v;
            }
        }
        if (seen != n) {
            LOG.trace("topoSort: cycle detected, only %d of %d vertices ordered", seen, n);
            return null;
        }
        return q;
    }

    /** Marks every vertex reachable from {@code src} (source included). */
    public void markReachable(int src, boolean[] mark) {
        int[] stack = new int[n];
        int top = 0;
        stack[top++] = src;
        mark[src] = true;
        while (top > 0) {
            int u = stack[--top];
            for (int e = head[u]; e != -1; e = nxt[e]) {
                int v = to[e];
                if (!mark[v]) { mark[v] = true; stack[top++] = v; }
            }
        }
    }
}
