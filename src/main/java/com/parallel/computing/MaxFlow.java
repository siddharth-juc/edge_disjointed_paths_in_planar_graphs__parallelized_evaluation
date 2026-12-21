package com.parallel.computing;

import java.util.Arrays;

/** Dinic max flow on an integer-capacity network, with access to individual edge flows. */
public final class MaxFlow {

    private static final Log.Logger LOG = Log.of(MaxFlow.class);

    private final int n;
    private final int[] head, to, nxt, cap, orig;
    private int cnt;
    private final int[] level, iter, queue;

    public MaxFlow(int n, int maxEdges) {
        this.n = n;
        head = new int[n];
        Arrays.fill(head, -1);
        int cap2 = Math.max(2, 2 * maxEdges);
        to = new int[cap2]; nxt = new int[cap2]; cap = new int[cap2]; orig = new int[cap2];
        level = new int[n];
        iter = new int[n];
        queue = new int[n];
    }

    public int addEdge(int u, int v, int c) {
        int e = cnt;
        to[cnt] = v; cap[cnt] = c; orig[cnt] = c; nxt[cnt] = head[u]; head[u] = cnt++;
        to[cnt] = u; cap[cnt] = 0; orig[cnt] = 0; nxt[cnt] = head[v]; head[v] = cnt++;
        return e;
    }

    public int maxFlow(int s, int t) {
        int flow = 0;
        int rounds = 0;
        while (bfs(s, t)) {
            System.arraycopy(head, 0, iter, 0, n);
            int f;
            while ((f = dfs(s, t, Integer.MAX_VALUE)) > 0) { flow += f; rounds++; }
        }
        LOG.debug("max flow %d -> %d after %d augmentations", s, flow, rounds);
        return flow;
    }

    private boolean bfs(int s, int t) {
        Arrays.fill(level, -1);
        int qh = 0, qt = 0;
        queue[qt++] = s;
        level[s] = 0;
        while (qh < qt) {
            int u = queue[qh++];
            for (int e = head[u]; e != -1; e = nxt[e]) {
                if (cap[e] > 0 && level[to[e]] < 0) {
                    level[to[e]] = level[u] + 1;
                    queue[qt++] = to[e];
                }
            }
        }
        return level[t] >= 0;
    }

    private int dfs(int u, int t, int pushed) {
        if (u == t || pushed == 0) return pushed;
        for (; iter[u] != -1; iter[u] = nxt[iter[u]]) {
            int e = iter[u];
            int v = to[e];
            if (cap[e] > 0 && level[v] == level[u] + 1) {
                int d = dfs(v, t, Math.min(pushed, cap[e]));
                if (d > 0) {
                    cap[e] -= d;
                    cap[e ^ 1] += d;
                    return d;
                }
            }
        }
        return 0;
    }

    public int headOf(int v) { return head[v]; }
    public int toOf(int e) { return to[e]; }
    public int nextOf(int e) { return nxt[e]; }
    public int flowOf(int e) { return orig[e] - cap[e]; }

    /** Removes one unit of flow from edge e (so a second path can be decomposed). */
    public void removeOneUnit(int e) {
        cap[e]++;
        cap[e ^ 1]--;
    }
}
