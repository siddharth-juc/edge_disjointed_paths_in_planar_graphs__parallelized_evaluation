package com.parallel.computing;

import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/**
 * In-memory DAG generators, mirroring {@code tools/make_synthetic.py} so a scaling run needs no Python.
 *
 * <ul>
 *   <li>{@link #layered} — wide, shallow, many parallel routes.</li>
 *   <li>{@link #citation} — preferential attachment, heavy-tailed in-degree.</li>
 *   <li>{@link #grid} — planar mesh oriented right and down.</li>
 * </ul>
 */
public final class SyntheticGraphs {

    private SyntheticGraphs() {}

    public static Dataset layered(int n, int m, int layers, long seed) {
        Random rnd = new Random(seed);
        int depth = Math.max(2, layers);
        int[] per = new int[depth];
        for (int i = 0; i < n; i++) per[i % depth]++;
        int[][] bounds = new int[depth][2];
        int start = 0;
        for (int i = 0; i < depth; i++) {
            bounds[i][0] = start;
            bounds[i][1] = start + per[i];
            start += per[i];
        }

        Set<Long> seen = new TreeSet<>();
        int guard = 0;
        while (seen.size() < m && guard++ < m * 20) {
            int layer = rnd.nextInt(depth - 1);
            int u = bounds[layer][0] + rnd.nextInt(Math.max(1, bounds[layer][1] - bounds[layer][0]));
            int v = bounds[layer + 1][0] + rnd.nextInt(Math.max(1, bounds[layer + 1][1] - bounds[layer + 1][0]));
            seen.add(((long) u << 32) | (v & 0xffffffffL));
        }
        int[] eu = new int[seen.size()];
        int[] ev = new int[seen.size()];
        int k = 0;
        for (long packed : seen) {
            eu[k] = (int) (packed >>> 32);
            ev[k] = (int) packed;
            k++;
        }
        return new Dataset("synthetic-layered", n, eu, ev);
    }

    public static Dataset citation(int n, int outDegree, long seed) {
        Random rnd = new Random(seed);
        int capacity = Math.max(4, n * outDegree);
        int[] eu = new int[capacity];
        int[] ev = new int[capacity];
        int count = 0;
        int[] pool = new int[2 * n];
        int poolSize = 0;
        pool[poolSize++] = 0;
        for (int v = 1; v < n; v++) {
            for (int d = 0; d < outDegree && count < capacity; d++) {
                int u = pool[rnd.nextInt(poolSize)];
                if (u != v) {
                    eu[count] = u;
                    ev[count] = v;
                    count++;
                }
            }
            pool[poolSize++] = v;
            pool[poolSize++] = v; // mild preferential attachment
        }
        int[] cu = new int[count];
        int[] cv = new int[count];
        System.arraycopy(eu, 0, cu, 0, count);
        System.arraycopy(ev, 0, cv, 0, count);
        return new Dataset("synthetic-citation", n, cu, cv);
    }

    public static Dataset grid(int k) {
        int n = k * k;
        int[] eu = new int[2 * k * (k - 1)];
        int[] ev = new int[2 * k * (k - 1)];
        int c = 0;
        for (int r = 0; r < k; r++) {
            for (int col = 0; col < k; col++) {
                int v = r * k + col;
                if (col + 1 < k) { eu[c] = v; ev[c] = v + 1; c++; }
                if (r + 1 < k) { eu[c] = v; ev[c] = v + k; c++; }
            }
        }
        return new Dataset("synthetic-grid-" + k, n, eu, ev);
    }
}

