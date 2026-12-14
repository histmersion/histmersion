# The testkit's public JVM API

`public-api.txt` records the testkit's public and protected JVM surface. `project/enforcement/TestkitApi.scala`
reads the compiled class files directly; no class is loaded or reflected on. It records class flags, parents and
interfaces, nested visibility, constructors, methods and fields, JVM descriptors, generic signatures, declared
exceptions and constant values. Method bodies, debug data, local and anonymous classes, and private members do not
enter the record. A public nested class inside a hidden outer class is hidden too.

This is the JVM surface, including compiler-generated public members and Scala package-private definitions that
compile to public JVM members. It conservatively records these rather than inferring Scala visibility from names.
It does not replace a Scala source compatibility check or record TASTy-only information such as opaque aliases
and inline method bodies. Changes in the compiler's generated public surface require deliberate review too.

`readCatalogue(id, query)` runs an import through the host's catalogue adapter: distinct parts, pagination with
cycle detection, record checks, optional-value warnings and dating against the harness clock and catalogue floor.
`readGazetteer(id)` uses the host's place checks and dataset-credit fallback. Their reports include accepted and
refused records, page or dataset failures, and the log lines and requests made during that run. The overload taking
an explicit catalogue part and `fetchGazetteer` remain raw guarded calls.

`refineSites(id, sites)` calls a staged site-type refiner through the guard with its manifest grants and
host-owned pacing. Duplicate or unrequested item answers are refused. Its HTTP uses the same offline,
record or replay transport as catalogue and gazetteer calls.

`media(id)` exposes guarded metadata and calls. `searchMedia`, `mediaTargets` and `completeMedia` lend the
contribution owner's HTTP grants and resolved credentials, check readiness and apply its request interval.
Searched collections retain individual unreadable items; Own batches retain asked/unanswered targets, ranks,
categories and per-item completion failures. The API-only test fixture registers both kinds.

Every `plugin-testkit/compile` reads the record again, even when compilation is cached. A missing record, addition,
removal or signature change fails with E-TESTKITAPI and a diff. The same check runs through `test` and any downstream
compilation of the testkit. Reader regression checks run with compilation; `plugin-testkit/testkitApiTest` also
runs them explicitly, writing fixtures under `target/`.

After reviewing an intentional API change, run:

```bash
sbt --client "plugin-testkit/testkitApiUpdate; plugin-testkit/compile; plugin-testkit/test"
```

`testkitApiUpdate` compiles the current sources with the normal compiler rules and formatting check before
rewriting the record; it does not require the old record to match. Review and commit the source change and record
together. `sbt --client "plugin-testkit/testkitApiCheck"` explicitly verifies the record without updating it.
