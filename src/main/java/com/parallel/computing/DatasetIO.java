package com.parallel.computing;

import java.io.BufferedReader;
import java.io.IOException;

import java.nio.file.Files;
import java.nio.file.Path;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Readers for the graph formats the solver is used with. All of them return a {@link Dataset} with
 * 0-indexed vertices; nothing here assumes acyclicity — call {@link Dataset#acyclic()} afterwards.
 *
 * <ul>
 *   <li>{@link #loadEdgeList} — this project's format: '#' comments, {@code n m}, then {@code u v}.</li>
 *   <li>{@link #loadMatrixMarket} — MatrixMarket coordinate files, real/integer/pattern, general or
 *       symmetric. The size line is consumed properly, not mistaken for an edge.</li>
 *   <li>{@link #loadSnap} — SNAP/KONECT style: whitespace-separated pairs, '#' comments, 1-indexed.</li>
 *   <li>{@link #loadBif} — Bayesian networks, which are DAGs by construction.</li>
 * </ul>
 */
public final class DatasetIO {

    private static final Log.Logger LOG = Log.of(DatasetIO.class);

    private DatasetIO() {}

    /** Picks a reader from the file extension: {@code .mtx}, {@code .bif}, otherwise edge list. */
    public static Dataset load(Path path) throws IOException {
        String fileName = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (fileName.endsWith(".mtx")) return loadMatrixMarket(path);
        if (fileName.endsWith(".bif")) return loadBif(path);
        return loadEdgeList(path);
    }

    // ------------------------------------------------------------------ edge list

    public static Dataset loadEdgeList(Path path) throws IOException {
        String name = path.getFileName().toString();
        try (BufferedReader in = Files.newBufferedReader(path)) {
            String line;
            int n = -1;
            List<int[]> edges = new ArrayList<>();
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\\s+");
                if (n < 0) {
                    if (parts.length < 2) throw new IOException("expected 'n m' header in " + path + ", got: " + line);
                    n = Integer.parseInt(parts[0]);
                    int declared = Integer.parseInt(parts[1]);
                    if (declared < 0) throw new IOException("negative edge count in " + path);
                    continue;
                }
                if (parts.length < 2) throw new IOException("malformed edge line in " + path + ": " + line);
                edges.add(new int[] {Integer.parseInt(parts[0]), Integer.parseInt(parts[1])});
            }
            if (n < 0) throw new IOException("missing 'n m' header in " + path);
            int[] eu = new int[edges.size()];
            int[] ev = new int[edges.size()];
            for (int i = 0; i < eu.length; i++) { eu[i] = edges.get(i)[0]; ev[i] = edges.get(i)[1]; }
            LOG.debug("read %s: n=%d, m=%d", name, n, eu.length);
            return new Dataset(name, n, eu, ev);
        }
    }

    // ------------------------------------------------------------------ MatrixMarket

    public static Dataset loadMatrixMarket(Path path) throws IOException {
        String name = path.getFileName().toString();
        try (BufferedReader in = Files.newBufferedReader(path)) {
            String header = in.readLine();
            if (header == null || !header.toLowerCase(java.util.Locale.ROOT).startsWith("%%matrixmarket")) {
                throw new IOException("not a MatrixMarket file: " + path);
            }
            boolean symmetric = header.toLowerCase(java.util.Locale.ROOT).contains("symmetric");
            boolean skew = header.toLowerCase(java.util.Locale.ROOT).contains("skew-symmetric");

            String line;
            int n = -1, nnz = -1;
            List<int[]> edges = new ArrayList<>();
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("%")) continue;
                String[] parts = line.split("\\s+");
                if (n < 0) {
                    // the size line: rows cols nnz -- consumed here and never treated as an edge
                    if (parts.length < 3) throw new IOException("malformed MatrixMarket size line in " + path + ": " + line);
                    n = Integer.parseInt(parts[0]);
                    nnz = Integer.parseInt(parts[2]);
                    continue;
                }
                if (parts.length < 2) throw new IOException("malformed entry in " + path + ": " + line);
                int u = Integer.parseInt(parts[0]) - 1;
                int v = Integer.parseInt(parts[1]) - 1;
                edges.add(new int[] {u, v});
                if (symmetric && u != v) edges.add(new int[] {v, u});
                if (skew && u != v) edges.add(new int[] {v, u});
            }
            if (n < 0) throw new IOException("missing MatrixMarket size line in " + path);
            if (nnz >= 0 && nnz != edges.size() && !symmetric && !skew) {
                LOG.warn("%s declares %d entries but holds %d", name, nnz, edges.size());
            }
            int[] eu = new int[edges.size()];
            int[] ev = new int[edges.size()];
            for (int i = 0; i < eu.length; i++) { eu[i] = edges.get(i)[0]; ev[i] = edges.get(i)[1]; }
            LOG.debug("read %s: n=%d, m=%d%s", name, n, eu.length, symmetric ? " (symmetric, expanded)" : "");
            return new Dataset(name, n, eu, ev);
        }
    }

    // ------------------------------------------------------------------ SNAP / KONECT

    /** Reads a whitespace-separated edge list. SNAP and KONECT are 1-indexed; pass false otherwise. */
    public static Dataset loadSnap(Path path, boolean oneIndexed) throws IOException {
        String name = path.getFileName().toString();
        List<int[]> edges = new ArrayList<>();
        int maxId = -1;
        try (BufferedReader in = Files.newBufferedReader(path)) {
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("%")) continue;
                String[] parts = line.split("\\s+");
                if (parts.length < 2) continue;
                int u, v;
                try {
                    u = Integer.parseInt(parts[0]);
                    v = Integer.parseInt(parts[1]);
                } catch (NumberFormatException e) {
                    continue; // header rows such as "Nodes: 100 Edges: 200"
                }
                if (oneIndexed) { u--; v--; }
                edges.add(new int[] {u, v});
                maxId = Math.max(maxId, Math.max(u, v));
            }
        }
        int[] eu = new int[edges.size()];
        int[] ev = new int[edges.size()];
        for (int i = 0; i < eu.length; i++) { eu[i] = edges.get(i)[0]; ev[i] = edges.get(i)[1]; }
        LOG.debug("read %s: n=%d, m=%d", name, maxId + 1, eu.length);
        return new Dataset(name, maxId + 1, eu, ev);
    }

    // ------------------------------------------------------------------ BIF

    /** Reads a Bayesian network: each {@code probability (X | A B)} line becomes edges A->X, B->X. */
    public static Dataset loadBif(Path path) throws IOException {
        String name = path.getFileName().toString();
        List<String> order = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        List<int[]> edges = new ArrayList<>();
        List<String[]> pendingEdges = new ArrayList<>();

        try (BufferedReader in = Files.newBufferedReader(path)) {
            String raw;
            while ((raw = in.readLine()) != null) {
                String line = raw.trim();
                String lower = line.toLowerCase(java.util.Locale.ROOT);
                if (lower.startsWith("variable") && line.contains("{")) {
                    String[] parts = line.split("\\s+");
                    if (parts.length > 1) declare(parts[1].trim(), order, index);
                } else if (lower.startsWith("probability")) {
                    int open = line.indexOf('(');
                    int close = line.lastIndexOf(')');
                    if (open < 0 || close <= open) continue;
                    String head = line.substring(open + 1, close);
                    String[] halves = head.split("\\|");
                    String child = halves[0].trim();
                    declare(child, order, index);
                    if (halves.length > 1) {
                        for (String parent : halves[1].replace(",", " ").trim().split("\\s+")) {
                            if (!parent.isEmpty()) pendingEdges.add(new String[] {parent, child});
                        }
                    }
                }
            }
        }
        for (String[] pe : pendingEdges) {
            Integer from = index.get(pe[0]);
            Integer to = index.get(pe[1]);
            if (from != null && to != null) edges.add(new int[] {from, to});
        }
        int[] eu = new int[edges.size()];
        int[] ev = new int[edges.size()];
        for (int i = 0; i < eu.length; i++) { eu[i] = edges.get(i)[0]; ev[i] = edges.get(i)[1]; }
        LOG.debug("read %s: n=%d, m=%d", name, order.size(), eu.length);
        return new Dataset(name, order.size(), eu, ev);
    }

    private static void declare(String vertex, List<String> order, Map<String, Integer> index) {
        if (!index.containsKey(vertex)) {
            index.put(vertex, order.size());
            order.add(vertex);
        }
    }
}

