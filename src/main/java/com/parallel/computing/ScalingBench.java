package com.parallel.computing;

import java.io.IOException;
import java.io.Writer;

import java.nio.file.Files;
import java.nio.file.Path;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Serial-versus-parallel scaling run: every dataset, both variants, 1 to N cores.
 *
 * <pre>
 * java -cp target/classes com.parallel.computing.ScalingBench --synthetic --queries 200 --repeats 3 \
 *      --max-threads 4 --csv scaling.csv datasets/*.txt
 * </pre>
 *
 * Flags: {@code --queries N}, {@code --repeats R} (median is reported), {@code --max-threads T},
 * {@code --variant vertex|edge|both}, {@code --csv path}, {@code --synthetic} (adds the in-memory
 * generated graphs). Any remaining argument is treated as a dataset file.
 *
 * Methodology: the graph is preprocessed once, a warm-up pass runs before any measurement, each engine
 * is timed {@code --repeats} times and the median is reported, and every engine answers the same query
 * list. Speedup is against the serial engine on the same dataset and variant.
 */
public final class ScalingBench {

    private static final Log.Logger LOG = Log.of(ScalingBench.class);

    private ScalingBench() {}

    public static void main(String[] args) throws IOException {
        int queryCount = 200;
        int repeats = 3;
        int maxThreads = 4;
        String variant = "both";
        boolean synthetic = false;
        Path csvPath = null;
        List<Path> files = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--queries" -> queryCount = Integer.parseInt(args[++i]);
                case "--repeats" -> repeats = Integer.parseInt(args[++i]);
                case "--max-threads" -> maxThreads = Integer.parseInt(args[++i]);
                case "--variant" -> variant = args[++i];
                case "--csv" -> csvPath = Path.of(args[++i]);
                case "--synthetic" -> synthetic = true;
                default -> files.add(Path.of(args[i]));
            }
        }
        if (maxThreads < 1) throw new IllegalArgumentException("--max-threads must be at least 1");
        if (repeats < 1) throw new IllegalArgumentException("--repeats must be at least 1");

        List<Dataset> datasets = new ArrayList<>();
        for (Path f : files) {
            Dataset d = DatasetIO.load(f);
            datasets.add(d.isAcyclic() ? d : d.acyclic());
        }
        if (synthetic) {
            datasets.add(SyntheticGraphs.grid(300));
            datasets.add(SyntheticGraphs.citation(50_000, 5, 7));
            datasets.add(SyntheticGraphs.layered(100_000, 500_000, 20, 7));
        }
        if (datasets.isEmpty()) {
            LOG.error("no datasets: pass file paths and/or --synthetic");
            return;
        }

        boolean doVertex = !variant.equals("edge");
        boolean doEdge = !variant.equals("vertex");

        List<String> csv = new ArrayList<>();
        csv.add("dataset,n,m,variant,engine,threads,queries,repeats,median_ms,feasible,speedup");

        LOG.info("cores available: %d (performance pool %d)", ParallelSolver.defaultThreads(),
                ParallelSolver.performanceThreads());
        LOG.info("datasets: %d, queries: %d, repeats: %d, max threads: %d",
                datasets.size(), queryCount, repeats, maxThreads);

        for (Dataset data : datasets) {
            long t0 = System.nanoTime();
            Preprocessed pre = data.toPreprocessed();
            long buildMs = (System.nanoTime() - t0) / 1_000_000;

            Random rnd = new Random(42);
            int[][] queries = new int[queryCount][];
            for (int i = 0; i < queryCount; i++) queries[i] = pickTerminals(rnd, data.n);

            System.out.printf(Locale.ROOT, "%n=== %s: n=%d m=%d, preprocessing %d ms ===%n",
                    data.name, data.n, data.edgeCount(), buildMs);

            if (doVertex) runVariant(data, pre, queries, false, repeats, maxThreads, csv);
            if (doEdge) runVariant(data, pre, queries, true, repeats, maxThreads, csv);
        }

        if (csvPath != null) {
            Files.createDirectories(csvPath.toAbsolutePath().getParent());
            try (Writer w = Files.newBufferedWriter(csvPath)) {
                for (String line : csv) { w.write(line); w.write('\n'); }
            }
            LOG.info("wrote %s", csvPath);
        }
    }

    private static void runVariant(Dataset data, Preprocessed pre, int[][] queries, boolean edgeDisjoint,
                                   int repeats, int maxThreads, List<String> csv) {
        String label = edgeDisjoint ? "edge" : "vertex";
        System.out.printf(Locale.ROOT, "  %-7s %-12s %8s %10s%n", label, "engine", "threads", "median ms");

        // warm-up: JIT and cache, never measured
        new SerialEngine().decideAll(pre, queries, edgeDisjoint);
        if (maxThreads > 1) new ParallelEngine(Math.min(maxThreads, 2)).decideAll(pre, queries, edgeDisjoint);

        long serialMicros = 0;
        boolean[] reference = null;
        int mismatches = 0;
        for (int threads = 1; threads <= maxThreads; threads++) {
            QueryEngine engine = threads == 1 ? new SerialEngine() : new ParallelEngine(threads);
            long[] samples = new long[repeats];
            int feasible = 0;
            for (int r = 0; r < repeats; r++) {
                long start = System.nanoTime();
                boolean[] out = engine.decideAll(pre, queries, edgeDisjoint);
                samples[r] = (System.nanoTime() - start) / 1_000;
                feasible = 0;
                for (boolean b : out) if (b) feasible++;
                if (reference == null) reference = out;
                else if (!Arrays.equals(reference, out)) mismatches++;
            }
            Arrays.sort(samples);
            long median = samples[repeats / 2];
            if (threads == 1) serialMicros = median;
            double speedup = serialMicros > 0 ? (double) serialMicros / median : 1.0;
            double medianMs = median / 1000.0;

            System.out.printf(Locale.ROOT, "  %-7s %-12s %8d %10.2f   x%.2f  (%d feasible)%n",
                    label, engine.name(), threads, medianMs, speedup, feasible);
            csv.add(String.format(Locale.ROOT, "%s,%d,%d,%s,%s,%d,%d,%d,%.3f,%d,%.3f",
                    data.name, data.n, data.edgeCount(), label, engine.name(), threads,
                    queries.length, repeats, medianMs, feasible, speedup));
        }
        if (mismatches > 0) {
            LOG.error("%s/%s: %d engine results disagree with the serial baseline", data.name, label, mismatches);
        } else {
            System.out.printf(Locale.ROOT, "  %-7s all engines agree with the serial baseline%n", label);
        }
    }

    private static int[] pickTerminals(Random rnd, int n) {
        if (n < 4) throw new IllegalArgumentException("need at least 4 vertices");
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

