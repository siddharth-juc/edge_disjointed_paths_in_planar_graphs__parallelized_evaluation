# Edge Disjointed Paths in Planar Graphs — Parallelized Evaluation (Maven project)

Implementation of the query data structure and decision procedure of

> T. Tholey, *Linear time algorithms for two disjoint paths problems on directed acyclic graphs*,
> Theoretical Computer Science 465 (2012) 35–48 — Theorem 7 and its use as the main result.

## Layout

```
pom.xml
src/main/java/com/parallel/computing/
    Graph.java              CSR digraph, reverse adjacency, topological sort, reachability
    DominatorTree.java      one-pass DAG dominators, LCA; virtual-root variant for two sources
    MaxFlow.java            Dinic with per-edge flow access
    TwoDisjointPaths.java   single-shot facade: solve(...) plus witness extraction
    Preprocessed.java       build once, query many; per-source-pair snapshot cache
    QueryEngine.java        strategy interface: one method set, two schedulers
    SerialEngine.java       one thread, queries in order
    ParallelEngine.java     fixed pool of N threads
    ParallelSolver.java     convenience facade that picks an engine by thread count
    Log.java                dependency-free logger with TRACE..OFF levels
    Bench.java              single-query timing
    ParallelBench.java      bulk throughput, sequential vs parallel
    ScalingBench.java       serial vs parallel sweep, 1..N cores, CSV output
    SyntheticGraphs.java    in-memory layered / citation / grid DAGs
    Dataset.java            immutable edge-list graph, acyclic conversion, canonical writer
    DatasetIO.java          readers: edge list, MatrixMarket, SNAP/KONECT, BIF
    DatasetRunner.java      runs the solver over a dataset file
datasets/
    README.md               dataset manifest, format, external sources
    water.bif               Bayesian network, read straight from BIF
    494_bus.mtx, bcspwr10.mtx           uploaded power-grid matrices (symmetric)
    494_bus-dag.txt, bcspwr10-dag.txt   the same, oriented into DAGs
src/test/java/com/parallel/computing/
    TwoDisjointPathsTest.java   JUnit 5 differential tests
    ParallelSolverTest.java     preprocessed and parallel equivalence tests
    BruteForce.java             exhaustive path-pair oracle (test scope only)
```

## Build and test

```bash
mvn test                  # compile + run the JUnit 6 suite
mvn test -Diters=60       # 60x the sample count, a few seconds
mvn package               # jar in target
mvn test -Dtest=TwoDisjointPathsTest#edgeDisjointMatchesBruteForce   # one test
```

Requires JDK 17 or newer (the pom sets `maven.compiler.release=17`). JUnit Jupiter 6.1.3, Maven Clean 3.5.0 and Surefire 3.7.0 are the only dependencies, both test scope.

## Choosing the right entry point

| Need | Use | Cost per query |
|---|---|---|
| One query, one graph | `TwoDisjointPaths.solve(...)` | full preprocessing |
| Many queries, same graph | `Preprocessed.of(...)` then `decide(...)` | O(1) after the first query per source pair |
| Many queries, want the paths | `Preprocessed.query(...)` | O(m) — builds a flow network |
| Bulk, spread over cores | `ParallelSolver.decideAll(...)` / `solveAll(...)` | as above, divided by threads |

The decision and the witness are separate on purpose. Measured at n = 100,000, m = 500,000:

| Workload | 200 queries |
|---|---|
| Decision, 200 distinct source pairs | 4260 ms (~21 ms each, dominator build dominates) |
| Decision, one shared source pair | 0 ms (all 200 together — O(1) each) |

## Serial versus parallel scaling

`ScalingBench` runs every dataset under both engines at 1..N threads and writes a CSV you can plot:

```bash
mvn -q compile
java -Xmx1g -cp target/classes com.parallel.computing.ScalingBench \
     --queries 200 --repeats 3 --max-threads 4 --csv scaling.csv \
     datasets/494_bus-dag.txt datasets/bcspwr10-dag.txt datasets/water.bif --synthetic
```

| Flag | Meaning |
|---|---|
| `--queries N` | queries per dataset (default 200) |
| `--repeats R` | timed repetitions, median reported (default 3) |
| `--max-threads T` | sweep 1..T threads (default 4) |
| `--variant vertex\|edge\|both` | which variant to measure |
| `--csv path` | write the results table |
| `--synthetic` | add the layered, citation and grid graphs |

Methodology: the graph is preprocessed once, outside the timed region; a warm-up pass runs before any
measurement; each engine is timed `--repeats` times and the median is reported; every engine answers the
identical query list, and the run **verifies** that all engines returned the same decisions as the serial
baseline, so a speedup can never come from doing less work.

CSV columns: `dataset,n,m,variant,engine,threads,queries,repeats,median_ms,feasible,speedup`.

## Parallelism

Queries are independent, so they parallelise cleanly; a single query is a short sequential pipeline.

```java
Preprocessed pre = Preprocessed.of(n, eu, ev);
int[][] queries = {{s1, s2, t1, t2}, ...};

boolean[] answers = ParallelSolver.decideAll(pre, queries, false, ParallelSolver.performanceThreads());
TwoDisjointPaths.Result[] results = ParallelSolver.solveAll(pre, queries, false, 4);
```

`defaultThreads()` is `Runtime.availableProcessors()`. `performanceThreads()` halves that above four
logical cores, which on a 4P + 4E Apple Silicon chip gives 4: the efficiency cores run at roughly a third
of the performance cores and share the same memory bandwidth, so a pool sized to the P-cores is usually
faster than one sized to all eight. Measure both.

Sharing one `Preprocessed` across threads is safe: the graph and topological order are immutable, the
cache is a `ConcurrentHashMap`, and each query allocates its own working memory. At most
`Preprocessed.MAX_CACHED_SOURCE_PAIRS` (8) source pairs are cached; the cache clears when full.

Run the throughput benchmark on your own machine:

```bash
mvn -q compile
java -cp target/classes com.parallel.computing.ParallelBench 100000 500000 200
```

## Data ingestion

`DatasetIO` reads the formats these problems usually arrive in and returns a `Dataset`, which converts
to `Preprocessed` or to an acyclic copy:

```java
Dataset data = DatasetIO.load(Path.of("bcspwr10.mtx"));   // .mtx / .bif / else edge list
if (!data.isAcyclic()) data = data.acyclic();             // drops back edges, reports how many
Preprocessed pre = data.toPreprocessed();
```

| Reader | Handles |
|---|---|
| `loadEdgeList` | this project's format: `#` comments, `n m`, then `u v` |
| `loadMatrixMarket` | coordinate real / integer / pattern, general or symmetric; the `rows cols nnz` size line is consumed, never treated as an edge |
| `loadSnap(path, oneIndexed)` | SNAP and KONECT: whitespace pairs, `#` comments, 1-indexed |
| `loadBif` | Bayesian networks; each `probability (X \| A B)` becomes `A->X`, `B->X` |

`Dataset.acyclic()` orders vertices by DFS post-order and drops every edge pointing backwards, keeping a
maximal acyclic subgraph. The dropped count is reported on `droppedBackEdges`.

## Datasets

`datasets/` holds the two uploaded power-grid matrices, their acyclic orientations, and `water.bif` — a
Bayesian network read straight from BIF. The synthetic generators and the SNAP/MatrixMarket converters
live in `tools/` if you want more. See `datasets/README.md`.

```bash
mvn -q compile
java -cp target/classes com.parallel.computing.DatasetRunner datasets/bcspwr10-dag.txt 200 4
java -cp target/classes com.parallel.computing.DatasetRunner datasets/bcspwr10.mtx 200 4 --acyclic
java -cp target/classes com.parallel.computing.DatasetRunner datasets/water.bif 100 4
java -cp target/classes com.parallel.computing.DatasetRunner cit-HepPh.txt 200 4 --snap --acyclic
```

## Logging

All diagnostic output goes through `com.parallel.computing.Log`, a small dependency-free logger. It
writes to **stderr** by default, so stdout stays clean for data.

| Level | What it shows |
|---|---|
| `TRACE` | working graph size, topological sort, dominator tree summary, `lca_T(t1,t2)`, the decision |
| `DEBUG` | max-flow value and augmentation count, the extracted witness, cache activity |
| `INFO` | default; pool sizes, benchmark results |
| `WARN`, `ERROR` | reserved |
| `OFF` | silence |

Set the level with a system property or an environment variable. The property wins when both are set:

```bash
java -Dparallel.computing.log.level=trace -cp target/classes com.parallel.computing.ParallelBench
PARALLEL_COMPUTING_LOG_LEVEL=trace mvn test
mvn test -Dparallel.computing.log.level=debug
```

Both are read once, when `Log` is class-loaded. At runtime: `Log.setLevel(Log.Level.TRACE)`,
`Log.getLevel()`, `Log.setStream(printStream)` to redirect, `Log.setStream(null)` to restore stderr. A
handle is obtained per class and is cheap to hold statically:

```java
private static final Log.Logger LOG = Log.of(MyClass.class);
LOG.trace("visited %d vertices", count);   // formatted only when the level is enabled
```

Unknown level names fall back to `INFO`; aliases are accepted (`FINEST` → `TRACE`, `WARNING` → `WARN`,
`SEVERE` → `ERROR`).

## API

```java
TwoDisjointPaths.Result r = TwoDisjointPaths.solve(
        n, eu, ev,        // vertex count, parallel edge arrays; the graph must be acyclic
        s1, s2, t1, t2,   // four pairwise distinct terminals
        edgeDisjoint);    // false = vertex-disjoint, true = edge-disjoint

r.feasible          // is there a disjoint pair for some assignment?
r.straightPairing   // does the witness pair s1->t1, s2->t2 (else it is crossed)?
r.path1, r.path2    // the witness paths, as vertex sequences
```

## What is implemented

| Paper element | Status |
|---|---|
| Reachability pruning, virtual root joined to `s1`, `s2` | done |
| Dominator tree on a DAG (one topological pass, no augmented copy) | done |
| LCA and level-ancestor queries | done |
| `VertexDisjointTuple` decision, O(1) per query | done |
| `EdgeDisjointTuple` decision via the `indeg*` criterion, O(1) per query | done |
| Witness extraction | done, via a 2-unit max flow |
| `Construct` / `Paths` / `Edges` (Lemma 6, Fig. 3) | not implemented |
| Section 4: fixed-assignment 2-VDPP solver | not implemented |

The API answers the paper's *tuple* question: disjoint paths exist for **some** assignment of sinks to
sources, and `straightPairing` reports which one the witness realized. The prescribed
s1–t1 / s2–t2 decision is what Section 4 adds.

## Design notes

- **Dominators on a DAG are one pass.** `idom(v)` is the intersection of the predecessors' dominator
  sets, so a topological sweep with an intersect-by-climbing routine suffices. The climb must break depth
  ties explicitly, or two predecessors at equal depth loop forever.
- **No augmented copy.** `DominatorTree.forSources` gives the virtual root the index `n` and seeds
  `idom(s1) = idom(s2) = root`, so the graph is never copied per query.
- **In-degrees must be pruned in-degree.** The edge-disjoint criterion counts in-edges among surviving
  vertices, plus one for the virtual root's edge into each source. Using the raw in-degree silently
  breaks the criterion on graphs with pruned vertices.
- **Pairing is read off both ends.** A witness is straight when `s1→t1` and `s2→t2`; deciding it from the
  first vertex alone is wrong whenever the flow decomposition returns the other path first.
- Pruning removes edges but keeps pruned vertices as isolated nodes, so `n` does not shrink; the trace
  line `dominator tree: ... unreachable=N` reports how many those are.

## Tests

`TwoDisjointPathsTest` and `ParallelSolverTest` check every layer against brute force on random DAGs:

- dominator tree vs bitset intersection of dominator sets;
- vertex- and edge-disjoint decisions and witnesses vs enumeration of all simple path pairs;
- `Preprocessed.query` and `decide` vs the single-shot solver, including after cache eviction;
- parallel bulk results vs sequential, at 1 and 4 threads, for both variants;
- `SerialEngine` vs `ParallelEngine` at 1, 2, 3 and 4 threads, decisions and pairings alike;
- hand-built cases: crossed-only pairing, forced shared vertex (vertex = no, edge = yes), unreachable
  sink, non-distinct terminals, cyclic input, out-of-range vertices, malformed queries;
- logging: `TRACE` emits through a redirected stream, `OFF` emits nothing, level names parse;
- ingestion: every reader against inline fixtures, the acyclic conversion, and a round trip through the
  canonical writer.

`mvn test` runs 33 tests in under a second. `-Diters=N` multiplies the random sample count.


### Plotting the result

`ScalingChart` reads that CSV and writes a PNG and an SVG from the same drawing code — `java.awt` for the
raster file, plain text for the vector one, no dependencies:

```bash
java -cp target/classes com.parallel.computing.ScalingChart \
     --in scaling.csv --out scaling --metric speedup

java -cp target/classes com.parallel.computing.ScalingChart \
     --in scaling.csv --out scaling-vertex --metric ms --variant vertex
```

| Flag | Meaning |
|---|---|
| `--in file.csv` | the `ScalingBench` output |
| `--out prefix` | writes `prefix.png` and `prefix.svg` |
| `--metric speedup\|ms` | y-axis: speedup against one thread, or median milliseconds |
| `--variant vertex\|edge\|both` | which rows to include; `both` puts the variant in the legend |
| `--title text` | override the chart title |

The speedup chart draws a dashed "no gain" line at 1.0, so a series below it is a slowdown.

### Overleaf / LaTeX

`ScalingTex` writes a pgfplots figure with the data embedded as coordinates, so there is no second file
to upload and the plot inherits your document's fonts:

```bash
java -cp target/classes com.parallel.computing.ScalingTex \
     --in scaling.csv --out scaling.tex --variant vertex --columns 2
```

Add `\usepackage{pgfplots}` to the preamble and `\input{scaling}` where the figure belongs. For a
standalone PDF, add `--standalone` and compile the file directly with `pdflatex`.

| Flag | Meaning |
|---|---|
| `--in`, `--out` | CSV in, `.tex` out |
| `--metric speedup\|ms` | y-axis |
| `--variant vertex\|edge\|both` | which rows to plot |
| `--title`, `--caption`, `--label` | figure metadata |
| `--columns N` | legend columns |
| `--standalone` | emit a complete document instead of a `figure` environment |

Each series gets its own colour and marker from a fixed palette of eight, so lines stay distinguishable
in greyscale print.
