package com.parallel.computing;

import java.io.IOException;
import java.io.Writer;

import java.nio.file.Files;
import java.nio.file.Path;

import java.util.Arrays;

/**
 * An immutable edge-list graph: {@code n} vertices, {@code m} directed edges held as two parallel
 * arrays. Instances come from {@link DatasetIO} and are ready to hand to {@link Preprocessed}.
 *
 * <p>The class does not assume acyclicity; {@link #isAcyclic()} checks it and {@link #acyclic()}
 * returns an acyclic copy.
 */
public final class Dataset {

    private static final Log.Logger LOG = Log.of(Dataset.class);

    public final String name;
    public final int n;
    public final int[] eu;
    public final int[] ev;
    /** Number of edges removed by {@link #acyclic()}; zero for a dataset read as-is. */
    public final int droppedBackEdges;

    public Dataset(String name, int n, int[] eu, int[] ev) {
        this(name, n, eu, ev, 0);
    }

    public Dataset(String name, int n, int[] eu, int[] ev, int droppedBackEdges) {
        if (n < 0) throw new IllegalArgumentException("vertex count must be non-negative");
        if (eu.length != ev.length) throw new IllegalArgumentException("edge arrays differ in length");
        for (int i = 0; i < eu.length; i++) {
            if (eu[i] < 0 || eu[i] >= n || ev[i] < 0 || ev[i] >= n) {
                throw new IllegalArgumentException("edge " + i + " (" + eu[i] + "->" + ev[i]
                        + ") is outside 0.." + (n - 1));
            }
        }
        this.name = name;
        this.n = n;
        this.eu = eu;
        this.ev = ev;
        this.droppedBackEdges = droppedBackEdges;
    }

    public int edgeCount() { return eu.length; }

    public Graph toGraph() { return Graph.fromEdges(n, eu, ev); }

    public boolean isAcyclic() { return toGraph().topoSort() != null; }

    /** Builds the query structure. Throws {@link IllegalArgumentException} if the graph has a cycle. */
    public Preprocessed toPreprocessed() { return Preprocessed.of(n, eu, ev); }

    /**
     * Returns an acyclic copy: a DFS post-order defines a vertex order, and every edge that points
     * backwards in that order is dropped. The result keeps a maximal acyclic subgraph.
     */
    public Dataset acyclic() {
        int m = eu.length;
        int[] head = new int[n];
        Arrays.fill(head, -1);
        int[] to = new int[m];
        int[] next = new int[m];
        for (int i = 0; i < m; i++) {
            to[i] = ev[i];
            next[i] = head[eu[i]];
            head[eu[i]] = i;
        }

        int[] state = new int[n];          // 0 unvisited, 1 on stack, 2 finished
        int[] post = new int[n];
        int postSize = 0;
        int[] stackNode = new int[n];
        int[] stackEdge = new int[n];

        for (int root = 0; root < n; root++) {
            if (state[root] != 0) continue;
            int top = 0;
            stackNode[top] = root;
            stackEdge[top] = head[root];
            state[root] = 1;
            while (top >= 0) {
                int u = stackNode[top];
                int e = stackEdge[top];
                if (e != -1) {
                    stackEdge[top] = next[e];
                    int v = to[e];
                    if (state[v] == 0) {
                        state[v] = 1;
                        top++;
                        stackNode[top] = v;
                        stackEdge[top] = head[v];
                    }
                } else {
                    state[u] = 2;
                    post[postSize++] = u;
                    top--;
                }
            }
        }

        int[] rank = new int[n];
        for (int i = 0; i < n; i++) rank[post[n - 1 - i]] = i;

        int keep = 0;
        for (int i = 0; i < m; i++) if (rank[eu[i]] < rank[ev[i]]) keep++;
        int[] nu = new int[keep];
        int[] nv = new int[keep];
        int k = 0;
        for (int i = 0; i < m; i++) {
            if (rank[eu[i]] < rank[ev[i]]) { nu[k] = eu[i]; nv[k] = ev[i]; k++; }
        }
        int dropped = m - keep;
        LOG.debug("acyclic(%s): kept %d of %d edges, dropped %d", name, keep, m, dropped);
        return new Dataset(name, n, nu, nv, dropped);
    }

    /** Writes the canonical format: '#' comments, then {@code n m}, then one {@code u v} per line. */
    public void write(Path path) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        try (Writer w = Files.newBufferedWriter(path)) {
            w.write("# name: " + name + "\n");
            if (droppedBackEdges > 0) w.write("# acyclic: dropped " + droppedBackEdges + " back edges\n");
            w.write(n + " " + eu.length + "\n");
            StringBuilder sb = new StringBuilder(1 << 16);
            for (int i = 0; i < eu.length; i++) {
                sb.append(eu[i]).append(' ').append(ev[i]).append('\n');
                if (sb.length() > (1 << 15)) { w.write(sb.toString()); sb.setLength(0); }
            }
            w.write(sb.toString());
        }
    }

    @Override public String toString() {
        return name + " (n=" + n + ", m=" + eu.length + ")";
    }
}

