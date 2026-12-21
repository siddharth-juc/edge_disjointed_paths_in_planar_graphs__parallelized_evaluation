# Test datasets

The uploaded power-grid matrices and the Bayesian network are kept here.

## Format

```
# any number of '#' comment lines
n m
u v
u v
...
```

Vertices are `0..n-1`, one edge per line, `m` edges in total.

## What is included

| File | n | m | Source |
|---|---|---|---|
| `494_bus.mtx` | 494 | 1,666 arcs (1,081 entries) | `HB/494_bus`, SuiteSparse — symmetric admittance matrix, 494-bus power system |
| `494_bus-dag.txt` | 494 | 586 | the same matrix, oriented into a DAG (1,080 back edges dropped) |
| `bcspwr10.mtx` | 5,300 | 21,842 arcs | `HB/bcspwr10`, SuiteSparse — symmetric structure of the entire US power network |
| `bcspwr10-dag.txt` | 5,300 | 8,271 | the same matrix, oriented into a DAG (13,571 back edges dropped) |
| `water.bif` | 32 | 66 | water-distribution Bayesian network (BIF), a DAG by construction |

Both matrices are **undirected** in origin, so the `-dag.txt` files are an orientation produced by a DFS
post-order, not a property of the data. Results computed on them describe that DAG, not the power network.

`water.bif` is kept in its original form: the BIF reader loads it directly, so no conversion is needed.

## Running

```bash
mvn -q compile

# the raw matrices: orient them on load
java -cp target/classes com.parallel.computing.DatasetRunner datasets/494_bus.mtx 200 4 --acyclic
java -cp target/classes com.parallel.computing.DatasetRunner datasets/bcspwr10.mtx 200 4 --acyclic

# the pre-oriented edge lists
java -cp target/classes com.parallel.computing.DatasetRunner datasets/bcspwr10-dag.txt 200 4

# the Bayesian network, straight from BIF
java -cp target/classes com.parallel.computing.DatasetRunner datasets/water.bif 100 4
```

Arguments: file, number of random queries, thread count, then optional `--acyclic`, `--snap`,
`--zero-indexed`. Raise the heap for the larger matrix: `java -Xmx1g ...`.

## Reading them from Java

```java
Dataset data = DatasetIO.load(Path.of("datasets/bcspwr10.mtx"));   // .mtx / .bif / else edge list
if (!data.isAcyclic()) data = data.acyclic();                      // drops back edges, reports how many
Preprocessed pre = data.toPreprocessed();
```

## External sources worth downloading
All three are free and well documented.

- **SNAP** (`snap.stanford.edu/data/`) — citation and web graphs. `cit-HepPh`, `cit-HepTh`, `web-Google`
  are near-DAGs; use `--acyclic`. Most social graphs there are not DAGs at all.
- **SuiteSparse Matrix Collection** (`sparse.tamu.edu`) — thousands of matrices, including circuit and
  control-flow graphs that are acyclic or nearly so. Download MatrixMarket, then `--acyclic`.
- **KONECT** (`konect.cc`) — heterogeneous collection with several directed acyclic ones.

Check the vertex numbering convention before converting: SNAP is usually 1-indexed (the
converter assumes that), MatrixMarket is always 1-indexed.

## Caveats

- The solver throws on a cyclic input rather than silently dropping edges; run `--acyclic` first.
- The acyclic orientation depends on edge order.
- Terminals are picked uniformly at random, so on hub-heavy graphs most random quadruples are infeasible.

