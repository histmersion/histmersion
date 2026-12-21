# Native image

On `next`, CI's required `native` job builds `histmersion` and `histmersion-server` from each application's
`Runtime / fullClasspathAsJars`. Local native-image builds are forbidden by the owner's machine-memory rule.
Exporting commands, running the tracing agent, patching jars and running JVM tests do not build an image.

- **The JDK is pinned to GraalVM CE 25.6** (JDK 25.0.5.1), in `scripts/bundle/graalvm-pins.txt`: the
  official download and its SHA-256 per platform. In a checkout `.sdkmanrc` names it, so
  `sdk env install && sdk env` activates it; start the sbt server with that JDK before exporting commands.
  `scripts/bundle/native.py` refuses other JDK versions. CI provisions it from the pins file. It is an *innovation*
  release, which gets no fixes once the next one is out, so the pin moves with each new one. Its
  builder refuses a `java.*` class on the class path, so the build excludes `scala-java-time-tzdb_3`
  (a Scala.js time-zone database that scribe pulls onto the JVM); the binaries use the JDK's own
  time zones, which `histmersion-server --self-check` checks.
  It was 22.0.2 until tapir 1.13.31: the older `tapir-netty-server-sync` pulled ox 0.5.x, whose
  `DoNothingScope extends StructuredTaskScope`, and JEP 505 made that an interface in JDK 25. ox 1.0.x
  uses its own `ThreadHerd` over virtual threads instead, so the preview API is gone from the stack.
- **Trace the app after adding or upgrading a dependency.** Export both Runtime jar commands with
  `sbt --client "cli/nativeImageCommand; server/nativeImageCommand"`; this does not build either image.
  Prepare copied Runtime jars with `python3 scripts/bundle/native.py prepare
  --command target/native/histmersion-server.command --sloth path/to/sloth.jar` (on one line, with the pinned Sloth
  assembly). Run `python3 scripts/bundle/native.py trace --command target/native/histmersion-server.prepared.command
  --output target/native/traces/server` (on one line, with a fresh output directory).
  For the CLI prepare `histmersion.command`, then trace `histmersion.prepared.command` into a separate directory.
  To retain previously exercised paths,
  add `--merge-from` with the owning module's existing `reachability-metadata.json`.
  The helper traces the JVM self-check directly on Runtime jars, without sbt classes, and requires one consolidated
  output. Review that output when regenerating the module's single metadata file under `META-INF/native-image/`.
  Commit that file, then export the commands again to package the current metadata bytes in Runtime jars.
  `python3 scripts/bundle/native.py check` refuses legacy split files recursively, duplicate module files and
  malformed documents. Preparation also checks our metadata bytes in Runtime jars. Startup tracing does not prove
  reachability of application paths it never exercises; final M9 closure remains a separate check.
- **Config is loaded eagerly, on the main thread** (GraalVM `StackValue`), and never through
  `ConfigFactory.load()` — that folds system properties into HOCON and dotted keys like
  `io.netty.allocator.type` collide.
- **netty**: unpooled allocator (the pooled one mishandles `ByteBuf` refCnt natively) and the pure-Java
  NIO transport. The server's self-check examines the actual allocator and channel classes.
- **Logging is scribe**; `scribe-slf4j` bridges Flyway. No reflective logging backend.
- **Flyway** reads migrations through a generated `db/migration/index.txt`, because classpath scanning
  does not work in a native image. Adding a `V###__*.sql` file is enough.
- **sbt 2** puts module output at `target/out/jvm/<scalaVersion>/<name>/`, *not* `modules/<m>/target/`.

## Sloth and CI evidence

CI builds the pinned Sloth assembly, patches copies of the Runtime jars and verifies them with `SlothVerify.java`
before invoking native-image. The ordered classpath and source jars are preserved. Cached output is keyed by the
input jar, Sloth, verifier and ordered hierarchy digests; cache hits are checked and verified again. Failed
patching or verification cannot publish a prepared command. Each image consumes its consolidated startup tracing
output from the verified Sloth classpath. A cache pass attaches that metadata and verifies the jars again; the
metadata digest is checked again before linking.

Both binaries run `--self-check` after linking. They resolve JDK timezone offsets in winter and summer, including
Kathmandu's non-hour offset, and load their bundled configuration. The server also requires its linked web assets,
build id and every indexed migration. The checks require no database, running server or credentials.

The `native-linux-x64-<head>` CI artifact contains both executables in a tar archive, consolidated tracing output
and per-image evidence with the exact branch head, binary SHA-256, Sloth input/output identities and self-check
output. Native acceptance requires that job's URL and artifact identity in the
{{ repo_file("rewrite/m11/acceptance.md", "M11 ledger") }}; local JVM success cannot supply it.

Relink-kit production and installer integration belong to the following M11 slices. See
{{ repo_file("docs/adr/0075-prepare-verified-runtime-jars-for-ci-native-images.md", "ADR 0075") }} for S2's preparation contract.
