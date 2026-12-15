# S6 cache-off verification report

Source commit: `5c3e3bf81818dc14ff553a114f624a5a8052f283` on `m8-s6`.
The util-data verified source tree is `0bf1323c4945e8f759afb2a4c89fbe6f0db31377`.
No enforcement source, verification configuration or canary changed in this slice.

## Scope and production adapters

`util-data-verified` contains `exchange/Ancestry.scala`, `Mapping.scala` and `Selection.scala`.
The shipped `BundlePlan`, `PlanRelabels` and `PlanFolds` adapters call those decisions. The verified functions
accept every input and return an explicit refusal for invalid rename/fold selections. Their contracts cover
ancestry decisions and repeated evaluation, functional and injective renames into unoccupied names, terminal
fold targets and idempotent application. Private proof lemmas establish the recursive properties; public
functions have no preconditions excluding invalid selections.

Similarity, MinHash, Unicode/text processing, geometry and Diff3 remain unverified inputs. Generated product
laws exercise the adapters, including invalid selections, input permutations, Unicode ordering, many-to-one
folds and repeated planning. The complete unchanged `merge/plans.txt` replay checks all 16 scenarios and
24,602 lines, including issue IDs, hashes, ordering, conditional questions and detached apply effects.

## Toolchain and invocation

The run used the repository-pinned GraalVM (`25.6.5.1-graalce`, Java `25.0.5.1`) and sbt `2.1.2`.
Product compilation used Scala `3.10.2-RC2`. Stainless was `0.11.2` with its pinned compiler
`3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY` and pinned library source digest
`29ab916e1ad741b259874fa91a86b739a8fa544e3620abc0538454a6afd656ba`.
The native Z3 library reported `5.4.1.0`, build `145c0c51570a357cc558ce898ce77573ba9d4fbf`.

The previous sbt server was shut down. A fresh server process inherited:

```sh
JAVA_TOOL_OPTIONS='-Djava.awt.headless=true -Dhistmersion.verify.fresh=true'
```

Its verification task prefix was the following, followed by root test compilation and the requested test matrix:

```text
sbt --server -batch "kernel-verified/verify; util-jobs-verified/verify; util-data-verified/verify; library-verified/verify; research-verified/verify; automation-verified/verify"
```

The verification task reads `histmersion.verify.fresh` and passes `--vc-cache=false` to Stainless.
The generated configuration retained `solvers = "nativez3"`, `timeout = 60`, `check-measures = yes`,
`infer-measures = yes` and `sat-precond = all`. No timeout, solver policy, specification or resource allowance
was changed. sbt's task-cache percentages in the log are separate from Stainless VC caching.

## Verdicts

| Part | VCs | Valid | Trivial | Cached | Invalid/unknown/timeout |
|---|---:|---:|---:|---:|---:|
| kernel-verified | 150 | 149 | 1 | 0 | 0 |
| util-jobs-verified | 213 | 207 | 6 | 0 | 0 |
| util-data-verified | 296 | 282 | 14 | 0 | 0 |
| library-verified | 521 | 498 | 23 | 0 | 0 |
| research-verified | 1,032 | 1,008 | 24 | 0 | 0 |

Every condition and termination check passed. Reports include lower verified dependencies, so the rows must
not be summed as distinct conditions. `automation-verified/verify` also passed with zero conditions; it has
no verified declarations to claim. The generated check compilation remains separate from shipped bytecode.

The complete JSON reports were preserved immediately after the cache-off tasks, before any subsequent sbt
process could replace the normal report locations with cached results:

| Preserved report under `target/m8-s6-proofs/` | SHA-256 |
|---|---|
| `kernel-verified.json` | `5541f4af40014275d9350c727f478bb1b9c815cd84d38e6831b1d7ceb0595cd2` |
| `util-jobs-verified.json` | `b27339055231c047b17d20ed41a11fc394121271cacecdc242c09f89f96f419d` |
| `util-data-verified.json` | `4e145894ad5a14028a815a1cfb9ac6e715379e7498d09d5d276bb6dc19ee7056` |
| `library-verified.json` | `0d43907d00386f0d4c97187e2d25ab3d38b028565207b04f79b5f60be9c1218f` |
| `research-verified.json` | `9a8c5e132a49e33db2640a8253767b5bc63344f9c6e8a234e476da12681b1749` |

The full invocation and proof verdicts are in `target/m8-s6-final-gates.log`. All five preserved reports contain
only `Valid` or `Trivial` statuses, with no `ValidFromCache`. The acceptance record documents the product laws,
native owner contracts, database restrictions, final tests and the remaining S5d media dependency.
