# Scala safety experiments

The findings and adoption proposal are in [`rewrite/spikes/safety.md`](../../rewrite/spikes/safety.md).
These sources are deliberately outside the product build. Negative fixtures are expected to fail compilation.
Nothing executes a plugin, opens a database, or runs the generic-constructor fixture.

Requirements: Scala CLI 1.19.0, Coursier `cs`, Python 3, a JDK with `javap`, and network access to Maven repositories.
The default compiler is the product pin, 3.10.2-RC2. Versions and flags are in `probe.py`.

```sh
python3 spikes/safety/run.py all
python3 spikes/safety/run.py nightly
python3 spikes/safety/run.py verify
```

`all` runs the pinned-compiler suite. `nightly` uses the exact additional compiler recorded in the report,
`3.11.0-RC1-bin-20261205-def595b-NIGHTLY`. It also reruns the separate `3.nightly` alias availability probe;
the comparison experiments always use the pinned nightly version.
Individual groups are `availability`, `features`, `libraries`, `integration`, `plugins`, `casts`, `web`, and `formatting`.
`integration` reads actual kernel/runtime sources from this checkout. Other fixtures are self-contained;
`provenance.json` identifies copied source revisions. The compiler-plugin group packages its descriptor into its jar
after compilation. `-Xplugin-require:safety-cast` prevents a missing plugin from masquerading as a successful test.

Each experiment writes a full command/diagnostic log and a small JSON record to `results/`. `expected.json` records
observed outcomes and diagnostic assertions; a mismatch fails the runner. `verify` checks the recorded results
without compiling. Generated class files, jars, compiler downloads used for inspection, and Scala CLI workspaces
stay under ignored `target/`. Recorded commands run from the repository root; commands and diagnostics use
repository-relative paths. External paths use placeholders such as `<coursier-cache>`, `<cache>`, `<java-home>`,
`<home>` and `<tmp>`. Results retain timings as evidence of the run.
The runner supplies absolute paths internally where tools require them, including compiler-plugin paths;
normalization applies when writing records.

| directory | purpose |
|---|---|
| `availability` | exact language flags and equivalent imports |
| `mutation` | readonly/update/alias/consume/array checks, Java/Ox gaps |
| `safe`, `safe-library`, `safe-consumer` | safe language restrictions and generic-constructor reproduction |
| `libraries` | pinned libraries, derivations, and a hypothetical trusted macro entry point |
| `plugins/api`, `plugins/kernel`, `plugins/arxiv` | original copied fixtures with Scaladoc removed |
| other `plugins` directories | explicit alternative designs used to locate API/trust/capture costs |
| `casts` | WrittenCode-based compiler plugin and macro/source-provenance canaries |
| `bytecode` | same `checkcast`/`instanceof` opcodes from different source constructs |
| `web` | Laminar plus a Kindlings codec under Scala.js |

The `@assumeSafe` fixtures explore a proposed trust boundary. They do not authorize any change to E-SUPPRESS.
The two macro-warning isolation experiments intentionally omit `-Werror`; their paired fatal-warning experiments
document why production must retain it. See the report before treating a successful compilation as a guarantee.
