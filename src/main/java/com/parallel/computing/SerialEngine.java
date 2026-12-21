package com.parallel.computing;

/** One thread, one query after another. The baseline every parallel run is measured against. */
public final class SerialEngine implements QueryEngine {

    private static final Log.Logger LOG = Log.of(SerialEngine.class);

    @Override public String name() { return "serial"; }

    @Override
    public boolean[] decideAll(Preprocessed pre, int[][] queries, boolean edgeDisjoint) {
        validate(queries);
        boolean[] out = new boolean[queries.length];
        for (int i = 0; i < queries.length; i++) {
            int[] q = queries[i];
            out[i] = pre.decide(q[0], q[1], q[2], q[3], edgeDisjoint);
        }
        LOG.trace("serial: decided %d queries", queries.length);
        return out;
    }

    @Override
    public TwoDisjointPaths.Result[] solveAll(Preprocessed pre, int[][] queries, boolean edgeDisjoint) {
        validate(queries);
        TwoDisjointPaths.Result[] out = new TwoDisjointPaths.Result[queries.length];
        for (int i = 0; i < queries.length; i++) {
            int[] q = queries[i];
            out[i] = pre.query(q[0], q[1], q[2], q[3], edgeDisjoint);
        }
        LOG.trace("serial: solved %d queries", queries.length);
        return out;
    }

    static void validate(int[][] queries) {
        for (int[] q : queries) {
            if (q == null || q.length < 4) {
                throw new IllegalArgumentException("each query must be {s1, s2, t1, t2}");
            }
        }
    }
}
