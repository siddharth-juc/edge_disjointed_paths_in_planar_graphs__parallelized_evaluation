package com.parallel.computing;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Random;

/**
 * Runs the solver over a dataset file.
 *
 * <pre>
 * java -cp target/classes com.parallel.computing.DatasetRunner datasets/git-commits.txt 200 4
 * java -cp target/classes com.parallel.computing.DatasetRunner bcspwr10.mtx 200 4 --acyclic
 * java -cp target/classes com.parallel.computing.DatasetRunner cit-HepPh.txt 200 4 --snap --acyclic
 * </pre>
 *
 * Arguments: file, [queries], [threads], then optional flags {@code --acyclic}, {@code --snap},
 * {@code --zero-indexed}. The reader is chosen from the extension ({@code .mtx}, {@code .bif},
 * otherwise edge list) unless {@code --snap} is given.
 */
public final class DatasetRunner {

    private static final Log.Logger LOG = Log.of(DatasetRunner.class);

    private DatasetRunner() {}

    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            LOG.error("usage: DatasetRunner <file> [queries] [threads] [--acyclic] [--snap] [--zero-indexed]");
            return;
        }
        Path file = Path.of(args[0]);
        int queryCount = 100;
        int threads = ParallelSolver.performanceThreads();
        boolean forceAcyclic = false, snap = false, zeroIndexed = false;

        int positional = 0;
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            if (a.equals("--acyclic")) { forceAcyclic = true; continue; }
            if (a.equals("--snap")) { snap = true; continue; }
            if (a.equals("--zero-indexed")) { zeroIndexed = true; continue; }
            if (a.startsWith("--")) { LOG.error("unknown flag %s", a); return; }
            if (positional == 0) queryCount = Integer.parseInt(a);
            else if (positional == 1) threads = Integer.parseInt(a);
            positional++;
        }

        Dataset data = snap ? DatasetIO.loadSnap(file, !zeroIndexed) : DatasetIO.load(file);
        LOG.info("dataset %s: n=%d m=%d", data.name, data.n, data.edgeCount());

        if (!data.isAcyclic()) {
            if (!forceAcyclic) {
                LOG.error("%s contains a cycle; re-run with --acyclic to drop back edges", data.name);
                return;
            }
            data = data.acyclic();
            LOG.info("oriented to a DAG: %d edges kept, %d back edges dropped",
                    data.edgeCount(), data.droppedBackEdges);
        }

        long t0 = System.nanoTime();
        Preprocessed pre = data.toPreprocessed();
        LOG.info("preprocessing: %d ms", (System.nanoTime() - t0) / 1_000_000);

        Random rnd = new Random(42);
        int[][] queries = new int[queryCount][];
        for (int i = 0; i < queryCount; i++) queries[i] = pickTerminals(rnd, data.n);

        long d0 = System.nanoTime();
        boolean[] decisions = ParallelSolver.decideAll(pre, queries, false, threads);
        long decideMs = (System.nanoTime() - d0) / 1_000_000;
        int feasible = 0;
        for (boolean b : decisions) if (b) feasible++;
        LOG.info("vertex-disjoint decision: %d queries in %d ms, %d feasible", queryCount, decideMs, feasible);

        long e0 = System.nanoTime();
        boolean[] edgeDecisions = ParallelSolver.decideAll(pre, queries, true, threads);
        long edgeMs = (System.nanoTime() - e0) / 1_000_000;
        int edgeFeasible = 0;
        for (boolean b : edgeDecisions) if (b) edgeFeasible++;
        LOG.info("edge-disjoint decision:   %d queries in %d ms, %d feasible", queryCount, edgeMs, edgeFeasible);

        int witnessBudget = Math.min(feasible, 20);
        if (witnessBudget > 0) {
            long w0 = System.nanoTime();
            int built = 0;
            for (int i = 0; i < queries.length && built < witnessBudget; i++) {
                if (!decisions[i]) continue;
                TwoDisjointPaths.Result r = pre.query(queries[i][0], queries[i][1], queries[i][2], queries[i][3], false);
                if (r.feasible) built++;
            }
            LOG.info("witness for %d feasible queries: %d ms", built, (System.nanoTime() - w0) / 1_000_000);
        }
    }

    private static int[] pickTerminals(Random rnd, int n) {
        if (n < 4) throw new IllegalArgumentException("need at least 4 vertices, dataset has " + n);
        int[] t = new int[4];
        boolean[] used = new boolean[n];
        int got = 0;
        while (got < 4) {
            int v = rnd.nextInt(n);
            if (!used[v]) { used[v] = true; t[got++] = v; }
        }
        return t;
    }
}

