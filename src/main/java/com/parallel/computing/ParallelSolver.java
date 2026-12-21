package com.parallel.computing;

/**
 * Bulk query entry points. Each call builds a {@link QueryEngine} and delegates, so the serial and
 * parallel paths share all their code below the scheduling layer.
 */
public final class ParallelSolver {

    private ParallelSolver() {}

    /** {@code Runtime.availableProcessors()}, including efficiency cores. */
    public static int defaultThreads() {
        return Math.max(1, Runtime.getRuntime().availableProcessors());
    }

    /**
     * A pool sized for CPU-bound work: half the logical processors when the machine reports more than
     * four, which on a 4P + 4E Apple Silicon chip yields 4. Never returns less than 1.
     */
    public static int performanceThreads() {
        int cores = defaultThreads();
        return cores <= 4 ? cores : Math.max(1, cores / 2);
    }

    /** Serial for {@code threads <= 1}, otherwise a fixed pool of that size. */
    public static QueryEngine engineFor(int threads) {
        return threads <= 1 ? new SerialEngine() : new ParallelEngine(threads);
    }

    public static TwoDisjointPaths.Result[] solveAll(int n, int[] eu, int[] ev, int[][] queries,
                                                     boolean edgeDisjoint, int threads) {
        return engineFor(threads).solveAll(Preprocessed.of(n, eu, ev), queries, edgeDisjoint);
    }

    public static TwoDisjointPaths.Result[] solveAll(Preprocessed pre, int[][] queries,
                                                     boolean edgeDisjoint, int threads) {
        return engineFor(threads).solveAll(pre, queries, edgeDisjoint);
    }

    public static boolean[] decideAll(Preprocessed pre, int[][] queries, boolean edgeDisjoint, int threads) {
        return engineFor(threads).decideAll(pre, queries, edgeDisjoint);
    }
}
