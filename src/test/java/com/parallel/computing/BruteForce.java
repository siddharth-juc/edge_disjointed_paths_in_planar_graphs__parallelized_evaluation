package com.parallel.computing;

import java.util.ArrayList;
import java.util.List;

/** Exponential oracle for small DAGs: enumerates simple path pairs, with a hard cap. */
public final class BruteForce {

    public static final int PATH_LIMIT = 1200;

    private BruteForce() {}

    /** All simple paths from s to t (at most {@code limit} of them). */
    public static List<int[]> allPaths(Graph g, int s, int t, int n, int limit) {
        List<int[]> out = new ArrayList<>();
        int[] cur = new int[n + 1];
        boolean[] used = new boolean[n];
        used[s] = true;
        cur[0] = s;
        dfs(g, s, t, used, cur, 1, out, limit);
        return out;
    }

    private static void dfs(Graph g, int u, int t, boolean[] used, int[] cur, int len, List<int[]> out, int limit) {
        if (out.size() >= limit) return;
        if (u == t) {
            int[] p = new int[len];
            System.arraycopy(cur, 0, p, 0, len);
            out.add(p);
            return;
        }
        for (int e = g.head[u]; e != -1; e = g.nxt[e]) {
            int v = g.to[e];
            if (!used[v]) {
                used[v] = true;
                cur[len] = v;
                dfs(g, v, t, used, cur, len + 1, out, limit);
                used[v] = false;
                if (out.size() >= limit) return;
            }
        }
    }

    /**
     * Whether some assignment of the two sinks to the two sources admits disjoint paths.
     * Returns null when the path enumeration hit its cap, so the instance must be skipped.
     */
    public static Boolean feasibleSomePairing(Graph g, int s1, int s2, int t1, int t2, int n, boolean edgeDisjoint) {
        Boolean straight = feasible(g, s1, s2, t1, t2, n, edgeDisjoint);
        if (straight == null) return null;
        if (straight) return Boolean.TRUE;
        return feasible(g, s1, s2, t2, t1, n, edgeDisjoint);
    }

    /** True/false, or null if enumeration was capped. */
    public static Boolean feasible(Graph g, int s1, int s2, int t1, int t2, int n, boolean edgeDisjoint) {
        List<int[]> p1 = allPaths(g, s1, t1, n, PATH_LIMIT);
        List<int[]> p2 = allPaths(g, s2, t2, n, PATH_LIMIT);
        if (p1.size() >= PATH_LIMIT || p2.size() >= PATH_LIMIT) return null;
        return anyPair(p1, p2, edgeDisjoint);
    }

    private static boolean anyPair(List<int[]> a, List<int[]> b, boolean edgeDisjoint) {
        for (int[] x : a) {
            for (int[] y : b) {
                if (edgeDisjoint ? edgesDisjoint(x, y) : verticesDisjoint(x, y)) return true;
            }
        }
        return false;
    }

    public static boolean verticesDisjoint(int[] a, int[] b) {
        for (int u : a) for (int v : b) if (u == v) return false;
        return true;
    }

    public static boolean edgesDisjoint(int[] a, int[] b) {
        for (int i = 0; i + 1 < a.length; i++) {
            for (int j = 0; j + 1 < b.length; j++) {
                if (a[i] == b[j] && a[i + 1] == b[j + 1]) return false;
            }
        }
        return true;
    }
}
