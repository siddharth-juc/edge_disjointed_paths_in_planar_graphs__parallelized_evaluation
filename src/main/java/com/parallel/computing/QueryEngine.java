package com.parallel.computing;

/**
 * A strategy for answering a batch of queries. The two implementations are {@link SerialEngine} and
 * {@link ParallelEngine}; everything above them is identical, so a serial/parallel comparison measures
 * only the scheduling.
 */
public interface QueryEngine {

    /** Short label used in reports, e.g. {@code "serial"} or {@code "parallel-4"}. */
    String name();

    /** Decision only, no witness. Results are in query order. */
    boolean[] decideAll(Preprocessed pre, int[][] queries, boolean edgeDisjoint);

    /** Full results, including the witness paths. Results are in query order. */
    TwoDisjointPaths.Result[] solveAll(Preprocessed pre, int[][] queries, boolean edgeDisjoint);
}
