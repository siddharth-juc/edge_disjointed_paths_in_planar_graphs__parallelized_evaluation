package com.parallel.computing;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A fixed pool of {@code threads} workers. Identical work to {@link SerialEngine}, only the scheduling
 * differs, so timing the two against each other isolates the effect of parallelism.
 */
public final class ParallelEngine implements QueryEngine {

    private static final Log.Logger LOG = Log.of(ParallelEngine.class);

    private final int threads;

    public ParallelEngine(int threads) {
        if (threads < 1) throw new IllegalArgumentException("threads must be at least 1");
        this.threads = threads;
    }

    public int threads() { return threads; }

    @Override public String name() { return "parallel-" + threads; }

    @Override
    public boolean[] decideAll(Preprocessed pre, int[][] queries, boolean edgeDisjoint) {
        SerialEngine.validate(queries);
        boolean[] out = new boolean[queries.length];
        if (queries.length == 0) return out;
        if (threads == 1 || queries.length == 1) {
            // no point paying for a pool when there is nothing to overlap
            return new SerialEngine().decideAll(pre, queries, edgeDisjoint);
        }
        ExecutorService pool = newPool(threads);
        try {
            List<Future<Boolean>> futures = new ArrayList<>(queries.length);
            for (int[] q : queries) {
                futures.add(pool.submit(() -> pre.decide(q[0], q[1], q[2], q[3], edgeDisjoint)));
            }
            for (int i = 0; i < out.length; i++) out[i] = futures.get(i).get();
            LOG.trace("parallel-%d: decided %d queries", threads, queries.length);
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while deciding queries", e);
        } catch (ExecutionException e) {
            throw rethrow(e);
        } finally {
            pool.shutdownNow();
        }
    }

    @Override
    public TwoDisjointPaths.Result[] solveAll(Preprocessed pre, int[][] queries, boolean edgeDisjoint) {
        SerialEngine.validate(queries);
        TwoDisjointPaths.Result[] out = new TwoDisjointPaths.Result[queries.length];
        if (queries.length == 0) return out;
        if (threads == 1 || queries.length == 1) {
            return new SerialEngine().solveAll(pre, queries, edgeDisjoint);
        }
        ExecutorService pool = newPool(threads);
        try {
            List<Future<TwoDisjointPaths.Result>> futures = new ArrayList<>(queries.length);
            for (int[] q : queries) {
                futures.add(pool.submit(() -> pre.query(q[0], q[1], q[2], q[3], edgeDisjoint)));
            }
            for (int i = 0; i < out.length; i++) out[i] = futures.get(i).get();
            LOG.trace("parallel-%d: solved %d queries", threads, queries.length);
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while solving queries", e);
        } catch (ExecutionException e) {
            throw rethrow(e);
        } finally {
            pool.shutdownNow();
        }
    }

    private static RuntimeException rethrow(ExecutionException e) {
        Throwable cause = e.getCause();
        if (cause instanceof RuntimeException re) return re;
        if (cause instanceof Error err) throw err;
        return new IllegalStateException("query failed", cause);
    }

    private static ExecutorService newPool(int threads) {
        AtomicInteger counter = new AtomicInteger();
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "dp2dag-worker-" + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        return Executors.newFixedThreadPool(threads, factory);
    }
}
