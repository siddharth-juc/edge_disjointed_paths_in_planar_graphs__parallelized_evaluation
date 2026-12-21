package com.parallel.computing;

import java.util.concurrent.ConcurrentHashMap;

/**
 * A graph prepared once and queried many times.
 *
 * <p>Building this costs O(n + m): the CSR structure and one topological order. Everything that depends
 * on the pair of sources — reachability pruning, the dominator tree of the virtual root, the
 * edge-disjointness prefix flags — is built lazily on first use and cached per source pair, so repeated
 * queries against the same pair are O(1) after the first.
 *
 * <p>Instances are safe to share across threads: the graph and topological order are immutable, the
 * cache is a {@link ConcurrentHashMap}, and every query allocates its own working memory. A race on the
 * same uncached source pair may build that snapshot twice; the result is still correct.
 *
 * <p>At most {@value #MAX_CACHED_SOURCE_PAIRS} source pairs are cached; the cache is cleared when it
 * fills, so memory stays bounded on long-running servers.
 */
public final class Preprocessed {

    private static final Log.Logger LOG = Log.of(Preprocessed.class);
    static final int MAX_CACHED_SOURCE_PAIRS = 8;

    private final int n;
    private final Graph g;
    private final int[] topo;
    private final ConcurrentHashMap<Long, Snapshot> bySources = new ConcurrentHashMap<>();

    /** Per-source-pair state: which vertices survive pruning, the dominator tree, the edge flags. */
    private static final class Snapshot {
        final boolean[] alive;
        final DominatorTree dt;
        final int[] badAncestor;
        /** In-degree restricted to surviving vertices: the raw degree would count pruned edges. */
        final int[] indegAlive;

        Snapshot(boolean[] alive, DominatorTree dt, int[] badAncestor, int[] indegAlive) {
            this.alive = alive;
            this.dt = dt;
            this.badAncestor = badAncestor;
            this.indegAlive = indegAlive;
        }
    }

    private Preprocessed(int n, Graph g, int[] topo) {
        this.n = n;
        this.g = g;
        this.topo = topo;
    }

    /** Preprocesses the graph. The input must be acyclic. */
    public static Preprocessed of(int n, int[] eu, int[] ev) {
        Graph g = Graph.fromEdges(n, eu, ev);
        int[] topo = g.topoSort();
        if (topo == null) throw new IllegalArgumentException("input graph is not acyclic");
        LOG.debug("preprocessed: n=%d, m=%d", n, g.edgeCount());
        return new Preprocessed(n, g, topo);
    }

    public int vertexCount() { return n; }

    public int edgeCount() { return g.edgeCount(); }

    /** Number of source pairs currently cached. */
    public int cachedSourcePairs() { return bySources.size(); }

    public void clearCache() { bySources.clear(); }

    /**
     * Answers one query. Safe to call concurrently from several threads.
     *
     * @return the outcome; {@link TwoDisjointPaths.Result#feasible} is true when the two sources can be
     *         joined to the two sinks by disjoint paths in some assignment
     */
    public TwoDisjointPaths.Result query(int s1, int s2, int t1, int t2, boolean edgeDisjoint) {
        if (!decide(s1, s2, t1, t2, edgeDisjoint)) return TwoDisjointPaths.Result.infeasible();
        Snapshot snap = snapshot(s1, s2);
        return TwoDisjointPaths.witness(n, g, snap.alive, s1, s2, t1, t2, edgeDisjoint);
    }

    /**
     * Answers the decision only. O(1) once the snapshot for this source pair is cached, and never
     * allocates the flow network the witness needs — so this is the method to use for bulk queries
     * where the paths themselves are not wanted.
     */
    public boolean decide(int s1, int s2, int t1, int t2, boolean edgeDisjoint) {
        TwoDisjointPaths.requireDistinctTerminals(s1, s2, t1, t2);
        checkVertex(s1, s2, t1, t2);

        Snapshot snap = snapshot(s1, s2);
        if (!snap.alive[t1] || !snap.alive[t2]) {
            LOG.trace("infeasible: %s unreachable from the sources", !snap.alive[t1] ? "t1" : "t2");
            return false;
        }

        int l = snap.dt.lca(t1, t2);
        LOG.trace("lca_T(%d, %d) = %d", t1, t2, l);

        boolean feasible;
        if (!edgeDisjoint) {
            // two internally vertex-disjoint paths from the virtual root exist iff its LCA is the root
            feasible = (l == n);
        } else {
            int isBadHere = (l != n && snap.indegAlive[l] == 1) ? 1 : 0;
            feasible = (snap.badAncestor[l] | isBadHere) == 0;
        }
        LOG.trace("decision: feasible=%b", feasible);
        return feasible;
    }

    private void checkVertex(int... vs) {
        for (int v : vs) {
            if (v < 0 || v >= n) {
                throw new IllegalArgumentException("vertex " + v + " out of range 0.." + (n - 1));
            }
        }
    }

    private Snapshot snapshot(int s1, int s2) {
        long key = ((long) s1 << 32) | (s2 & 0xffffffffL);
        Snapshot cached = bySources.get(key);
        if (cached != null) return cached;
        if (bySources.size() >= MAX_CACHED_SOURCE_PAIRS) bySources.clear();
        return bySources.computeIfAbsent(key, k -> build(s1, s2));
    }

    private Snapshot build(int s1, int s2) {
        boolean[] alive = new boolean[n];
        g.markReachable(s1, alive);
        g.markReachable(s2, alive);

        DominatorTree dt = DominatorTree.forSources(g, topo, alive, s1, s2);

        int[] indegAlive = new int[n + 1];
        for (int u = 0; u < n; u++) {
            if (!alive[u]) continue;
            for (int e = g.head[u]; e != -1; e = g.nxt[e]) {
                int v = g.to[e];
                if (alive[v]) indegAlive[v]++;
            }
        }

        // the virtual root contributes one in-edge to each source, exactly as the augmented graph did
        indegAlive[s1]++;
        indegAlive[s2]++;

        int root = n;
        int[] badAncestor = new int[n + 1];
        for (int v : topo) {
            if (!alive[v]) continue;
            int p = dt.idom[v];
            if (p == -1) continue;
            int badParent = (p != root && indegAlive[p] == 1) ? 1 : 0;
            badAncestor[v] = badAncestor[p] | badParent;
        }
        return new Snapshot(alive, dt, badAncestor, indegAlive);
    }
}
