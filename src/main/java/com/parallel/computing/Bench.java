package com.parallel.computing;

import java.util.Random;

/** Rough timing on a large DAG: preprocessing plus one query. */
public final class Bench {

    private static final Log.Logger LOG = Log.of(Bench.class);

    public static void main(String[] args) {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 200_000;
        int m = args.length > 1 ? Integer.parseInt(args[1]) : 1_000_000;
        Random rnd = new Random(7);

        int[] eu = new int[m];
        int[] ev = new int[m];
        for (int i = 0; i < m; i++) {
            int u = rnd.nextInt(n - 1);
            int v = u + 1 + rnd.nextInt(Math.min(n - u - 1, 64));
            eu[i] = u;
            ev[i] = v;
        }
        // force a feasible instance: two disjoint corridors, s1=0 s2=1 t1=n-2 t2=n-1
        int[] term = {0, 1, n - 2, n - 1};
        int[] eu2 = new int[m + 4];
        int[] ev2 = new int[m + 4];
        System.arraycopy(eu, 0, eu2, 0, m);
        System.arraycopy(ev, 0, ev2, 0, m);
        eu2[m] = 0; ev2[m] = 2;
        eu2[m + 1] = 2; ev2[m + 1] = n - 2;
        eu2[m + 2] = 1; ev2[m + 2] = 3;
        eu2[m + 3] = 3; ev2[m + 3] = n - 1;
        eu = eu2; ev = ev2;

        for (int rep = 0; rep < 3; rep++) {
            for (boolean edge : new boolean[] {false, true}) {
                long t0 = System.nanoTime();
                TwoDisjointPaths.Result r = TwoDisjointPaths.solve(n, eu, ev, term[0], term[1], term[2], term[3], edge);
                long ms = (System.nanoTime() - t0) / 1_000_000;
                LOG.info("%s n=%d m=%d -> %s in %d ms", edge ? "edge   " : "vertex ", n, m, r.feasible, ms);
            }
        }
        LOG.info("peak heap used: %d MiB", (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024));
    }
}
