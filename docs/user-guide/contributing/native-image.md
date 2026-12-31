# Native image

Next's native tasks live in {{ repo_file("project/enforcement/NativeImage.scala") }} and
{{ repo_file("project/enforcement/PartExtras.scala") }}. They use **Runtime** jars, including
runtime-scoped resources. Their outputs are `target/native/histmersion` and
`target/native/histmersion-server`.

## Build contract

The JDK pin comes from {{ repo_file(".sdkmanrc") }}. Release downloads and checksums are recorded
in {{ repo_file("scripts/bundle/graalvm-pins.txt") }}; changes must keep these coordinated. Do not
substitute master's remembered version or binary sizes for current evidence. Start the sbt server
with the pinned JDK; {{ repo_file("scripts/bundle/native.py") }} refuses other JDK versions.

The application task names are `cli/nativeImage` and `server/nativeImage`. CI does not build
the images: the server's image needs a 16 GB builder heap, more than a CI runner can give it. The owner's
Mac builds and self-checks both images, one build at a time: its pre-push queue does it for a
branch that touches the server, the native metadata, the build or the plugin SPI and host, and a
nightly job does it for `next`. **Lanes do not run native-image themselves on the shared
machine.** Exporting commands, patching jars, tracing on the JVM and running JVM tests do not
build an image. A passing JVM compile or a staged executable is not proof of native behavior.
Record the exact commit and the local build's log in {{ repo_file("rewrite/m11/acceptance.md") }}.

To inspect the build command without linking an image:

```bash
sbt --client "cli/nativeImageCommand; server/nativeImageCommand"
```

This writes argument files beside the intended outputs. It does not run native-image.

The Mac builds at full optimisation, the settings the relink kit and the release use. Setting
`HISTMERSION_NATIVE_PROOF=lean` adds `--parallelism=2 -J-XX:+UseParallelGC` to the written
commands, for a machine short of memory; `quick` also adds `-Ob`. No build sets it today, and the
relink kit's `native-image.args` never carries these options
({{ repo_file("docs/adr/0117-lean-native-proof-on-ci.md") }}).

The native build path builds the pinned Sloth assembly, patches copies of the Runtime jars and
verifies them with {{ repo_file("scripts/bundle/SlothVerify.java") }} before linking. It
preserves classpath order and source jars. The cache key includes the input jar, Sloth, verifier
and ordered hierarchy digests; cache hits are checked and verified again. Failed preparation
cannot publish a prepared command. It traces each verified classpath, attaches the consolidated
metadata through another verified cache pass, and checks its digest again before linking both
images sequentially. `native.py build` refuses to run unless `HISTMERSION_NATIVE_HOST=owner-mac`
(the owner's queue and nightly job) or CI is set, and writes per-image evidence beside each executable: the
exact branch head, binary SHA-256, Sloth input/output identities and self-check output. CI keeps
the cheap part: `native.py check` and the Sloth and verification tests (the `native-scripts`
job). Local JVM results do not supply native evidence.

## Metadata and runtime constraints

The contract is one `reachability-metadata.json` per module that owns native metadata.
`python3 scripts/bundle/native.py check` refuses legacy split files recursively, duplicate module
files and malformed documents. Preparation also checks our metadata bytes in Runtime jars against
the source files. Third-party jars retain their upstream metadata. Do not hand-maintain an
alternative reflection list.

After adding or upgrading a dependency, regenerate metadata with the pinned tracing agent:

1. Export both Runtime jar commands with the command above.
2. Prepare copied jars with the pinned Sloth assembly:

   ```bash
   python3 scripts/bundle/native.py prepare --command target/native/histmersion-server.command --sloth path/to/sloth.jar
   ```

3. Trace the JVM self-check into a fresh output directory:

   ```bash
   python3 scripts/bundle/native.py trace --command target/native/histmersion-server.prepared.command --output target/native/traces/server
   ```

   Add `--merge-from` with the owning module's existing `reachability-metadata.json` to retain
   previously exercised paths. The trace uses verified Runtime jars without sbt classes and must
   produce one consolidated file. For the CLI, prepare `histmersion.command`, then trace
   `histmersion.prepared.command` into a separate directory.
4. Review the output and update the owning module's single file under `META-INF/native-image/`.
   Commit it, then export the commands again to package the current metadata bytes in Runtime jars.

Startup tracing covers only the paths the self-check exercises. Final M9 application paths and
plugin loading need their own reachability evidence.

Runtime constraints remain: load configuration eagerly on the main thread, use Netty's unpooled
allocator and pure-Java NIO, keep the JDK time-zone database and required resources reachable,
and exercise `--self-check` on both images. Consult
{{ repo_file("rewrite/design/runtime.md") }} and the inherited
{{ repo_file("docs/adr/0035-native-image-build-and-jdk-constraints.md") }}. Master's automatic
tracing-on-`sbt run`, output sizes and optional Sloth fallback are not next's acceptance evidence.

Both application entry points guard eager configuration loading on the main platform thread.
Do not use `ConfigFactory.load()`: its system-property overlay can collide with dotted Netty keys.
Logging uses scribe with the `scribe-slf4j` bridge. Flyway reads the generated
`db/migration/index.txt`; adding a `V###__*.sql` migration updates that index. The new file must
also be a resource in the server's `reachability-metadata.json`, or the native image cannot read
it: `MigrationMetadataSuite` (architecture tests, run by CI and the pre-push check) fails until it is.

Both binaries run `--self-check` after linking. They load bundled reference configuration and
resolve JDK time-zone offsets in winter and summer, including Kathmandu's non-hour offset.
The server also checks the absence of a default database URL, the actual unpooled allocator and
NIO channel classes, linked web assets, the build id and every indexed migration. These startup
checks need no database, running server or credentials. They do not exercise complete application
workflows or full plugin loading.

## Relink kit and JVM mode

M11 S3 produces the portable kit: ordered patched jars, native arguments, checksums, manifest,
exact GraalVM version and resolver tools. S4 adds the installed Maven repository and plugin
templates. JVM mode uses that same kit; native mode includes plugins when linked. The retained
master scripts are not proof that next's SPI works with them.

S2's preparation contract is recorded in
{{ repo_file("docs/adr/0075-prepare-verified-runtime-jars-for-ci-native-images.md", "ADR 0075") }}.

For the currently available stage-only command and its limits, see
[Contributing](index.md#generated-files-and-packaging). For the plugin interface, see
[Developing plugins](../plugins/developing.md).
