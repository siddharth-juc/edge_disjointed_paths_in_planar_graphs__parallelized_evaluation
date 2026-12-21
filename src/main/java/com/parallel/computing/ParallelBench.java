package com.parallel.computing;

import java.util.Random;

/**
 * Throughput of many queries against one graph, sequential versus parallel.
 *
 * <pre>
 * java -cp target/classes com.parallel.computing.ParallelBench 200000 1000000 400
 * </pre>
 */
public final class ParallelBench {

    private static final Log.Logger LOG = Log.of(ParallelBench.class);

    public static void main(String[] args) {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 100_000;
        int m = args.length > 1 ? Integer.parseInt(args[1]) : 500_000;
        int queryCount = args.length > 2 ? Integer.parseInt(args[2]) : 200;

        Random rnd = new Random(7);
        int[] eu = new int[m];
        int[] ev = new int[m];
        for (int i = 0; i < m; i++) {
            int u = rnd.nextInt(n - 1);
            int v = u + 1 + rnd.nextInt(Math.min(n - u - 1, 64));
            eu[i] = u;
            ev[i] = v;
        }

        int[][] queries = new int[queryCount][];
        for (int i = 0; i < queryCount; i++) {
            int[] t = new int[4];
            boolean[] used = new boolean[n];
            int got = 0;
            while (got < 4) {
                int v = rnd.nextInt(n);
                if (!used[v]) { used[v] = true; t[got++] = v; }
            }
            queries[i] = t;
        }

        LOG.info("cores=%d (performance pool %d)", ParallelSolver.defaultThreads(), ParallelSolver.performanceThreads());

        long t0 = System.nanoTime();
        Preprocessed pre = Preprocessed.of(n, eu, ev);
        LOG.info("preprocessing: n=%d m=%d in %d ms", n, m, (System.nanoTime() - t0) / 1_000_000);

        // phase 1: every query has its own source pair, so each pays for a dominator build
        runPhase("distinct source pairs, decision", pre, queries, false, false);

        // phase 2: one source pair, varying sinks — the cached snapshot answers these in O(1)
        int[][] sameSources = new int[queryCount][];
        for (int i = 0; i < queryCount; i++) {
            sameSources[i] = new int[] {queries[i][0], queries[i][1], queries[i][2], queries[i][3]};
            sameSources[i][0] = 0;
            sameSources[i][1] = 1;
        }
        runPhase("shared source pair, decision", pre, sameSources, true, false);
        runPhase("shared source pair, with witness", pre, sameSources, true, true);
    }

    private static void runPhase(String label, Preprocessed pre, int[][] queries, boolean warmUp, boolean withWitness) {
        if (warmUp) {
            pre.query(queries[0][0], queries[0][1], queries[0][2], queries[0][3], false);
        }
        for (int threads : new int[] {1, 2, 4, 8}) {
            if (threads > 1 && threads > ParallelSolver.defaultThreads()) continue;
            long start = System.nanoTime();
            int feasible = 0;
            if (withWitness) {
                TwoDisjointPaths.Result[] results = ParallelSolver.solveAll(pre, queries, false, threads);
                for (TwoDisjointPaths.Result r : results) if (r.feasible) feasible++;
            } else {
                boolean[] decisions = ParallelSolver.decideAll(pre, queries, false, threads);
                for (boolean b : decisions) if (b) feasible++;
            }
            long ms = (System.nanoTime() - start) / 1_000_000;
            LOG.info("%s: threads=%d, %d queries in %d ms (%d feasible)",
                    label, threads, queries.length, ms, feasible);
        }
    }
}
