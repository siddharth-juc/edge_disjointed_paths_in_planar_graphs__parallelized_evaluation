package com.parallel.computing;

import java.util.Arrays;

/**
 * Dominator tree of a DAG.
 *
 * <p>On a DAG the immediate dominator of v is the intersection of the dominator sets of its
 * predecessors, so one pass in topological order suffices; no Lengauer-Tarjan is needed.
 * LCA and level-ancestor queries are answered with binary lifting.
 *
 * <p>{@link #forSources} builds the tree of a virtual root joined to two sources, without
 * materialising the augmented graph — this is what lets a graph be preprocessed once and queried
 * for many source pairs.
 */
public final class DominatorTree {

    private static final Log.Logger LOG = Log.of(DominatorTree.class);

    public final int root;
    public final int n;
    public final int[] idom;
    public final int[] depth;
    private final int[][] up;
    private final int log;

    /** Dominator tree of {@code root} inside the graph itself. */
    public DominatorTree(Graph g, int root, boolean[] alive, int[] topo) {
        this(g, root, g.n, alive, topo, -1, -1);
    }

    /**
     * Dominator tree of a virtual root that has exactly two out-edges, to {@code s1} and {@code s2}.
     * The virtual root gets the index {@code g.n}, so the tree has {@code g.n + 1} nodes.
     */
    public static DominatorTree forSources(Graph g, int[] topo, boolean[] alive, int s1, int s2) {
        return new DominatorTree(g, g.n, g.n + 1, alive, topo, s1, s2);
    }

    private DominatorTree(Graph g, int root, int nodeCount, boolean[] alive, int[] topo, int seedA, int seedB) {
        this.n = nodeCount;
        this.root = root;
        idom = new int[n];
        depth = new int[n];
        Arrays.fill(idom, -1);

        for (int i = 0; i < topo.length; i++) {
            int v = topo[i];
            if (!alive[v] || v == root) continue;
            int cand = (v == seedA || v == seedB) ? root : -1;
            for (int e = g.rhead[v]; e != -1; e = g.rnxt[e]) {
                int u = g.rto[e];
                if (!alive[u]) continue;
                if (u != root && idom[u] == -1) continue; // predecessor not reachable from the root
                cand = (cand == -1) ? u : intersect(cand, u);
            }
            if (cand == -1) continue; // unreachable: leave idom = -1
            idom[v] = cand;
            depth[v] = depth[cand] + 1;
        }

        if (LOG.isTraceEnabled()) {
            int unreachable = 0;
            for (int v = 0; v < n; v++) if (v != root && idom[v] == -1) unreachable++;
            LOG.trace("dominator tree: root=%d, unreachable=%d", root, unreachable);
        }

        log = Math.max(1, 32 - Integer.numberOfLeadingZeros(Math.max(1, n)));
        up = new int[log][n];
        for (int v = 0; v < n; v++) {
            up[0][v] = (idom[v] == -1) ? v : idom[v];
        }
        for (int k = 1; k < log; k++) {
            for (int v = 0; v < n; v++) {
                up[k][v] = up[k - 1][up[k - 1][v]];
            }
        }
    }

    private int intersect(int a, int b) {
        while (a != b) {
            if (a == -1) return b;
            if (b == -1) return a;
            if (depth[a] > depth[b]) {
                a = idom[a];
            } else if (depth[b] > depth[a]) {
                b = idom[b];
            } else {
                // equal depth and distinct nodes: climb both, or depth ties would loop forever
                a = idom[a];
                b = idom[b];
            }
        }
        return a;
    }

    public int lca(int a, int b) {
        if (depth[a] < depth[b]) { int t = a; a = b; b = t; }
        int diff = depth[a] - depth[b];
        for (int k = 0; k < log; k++) {
            if (((diff >>> k) & 1) != 0) a = up[k][a];
        }
        if (a == b) return a;
        for (int k = log - 1; k >= 0; k--) {
            if (up[k][a] != up[k][b]) { a = up[k][a]; b = up[k][b]; }
        }
        return up[0][a];
    }

    /** The child of {@code anc} on the tree path to {@code v}; -1 if anc is not a strict ancestor. */
    public int childTowards(int anc, int v) {
        if (anc == v) return -1;
        int cur = v;
        int target = depth[anc] + 1;
        int d = depth[v] - target;
        if (d < 0) return -1;
        for (int k = 0; k < log; k++) {
            if (((d >>> k) & 1) != 0) cur = up[k][cur];
        }
        return idom[cur] == anc ? cur : -1;
    }
}
