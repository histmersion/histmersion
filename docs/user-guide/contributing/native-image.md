# Native image

Next's native tasks live in {{ repo_file("project/enforcement/NativeImage.scala") }} and
{{ repo_file("project/enforcement/PartExtras.scala") }}. They use **Runtime** jars, including
runtime-scoped resources. Their outputs are `target/native/histmersion` and
`target/native/histmersion-server`.

## Build contract

The JDK pin comes from {{ repo_file(".sdkmanrc") }}. Release downloads and checksums are recorded
in {{ repo_file("scripts/bundle/graalvm-pins.txt") }}; changes must keep these coordinated. Do not
substitute master's remembered version or binary sizes for current evidence.

The application task names are `cli/nativeImage` and `server/nativeImage`. **Native images are
built and self-checked in CI. Do not run them locally on the shared machine.** A passing JVM
compile or a staged executable is not proof of native behavior. Record the exact commit, job
URL and artifact identity in {{ repo_file("rewrite/m11/acceptance.md") }}.

To inspect the build command without linking an image:

```bash
sbt --client "cli/nativeImageCommand; server/nativeImageCommand"
```

This writes argument files beside the intended outputs. It does not run native-image.

## Metadata and runtime constraints

M11 S2 owns tracing-agent regeneration on the pinned JDK, Sloth rewriting and verification, and
their required CI checks. The contract is one `reachability-metadata.json` per module; legacy
split metadata files are refused. Do not hand-maintain an alternative reflection list.

Runtime constraints remain: load configuration eagerly on the main thread, use Netty's unpooled
allocator and pure-Java NIO, keep the JDK time-zone database and required resources reachable,
and exercise `--self-check` on both images. Consult
{{ repo_file("rewrite/design/runtime.md") }} and the inherited
{{ repo_file("docs/adr/0035-native-image-build-and-jdk-constraints.md") }}. Master's automatic
tracing-on-`sbt run`, output sizes and optional Sloth fallback are not next's acceptance evidence.

At this revision the server's self-check validates its bundled reference settings and the absence
of a default database URL. Full plugin, resource and time-zone diagnostics are S2 acceptance work;
do not treat that current startup check as proof of them.

## Relink kit and JVM mode

M11 S3 produces the portable kit: ordered patched jars, native arguments, checksums, manifest,
exact GraalVM version and resolver tools. S4 adds the installed Maven repository and plugin
templates. JVM mode uses that same kit; native mode includes plugins when linked. The retained
master scripts are not proof that next's SPI works with them.

For the currently available stage-only command and its limits, see
[Contributing](index.md#generated-files-and-packaging). For the plugin interface, see
[Developing plugins](../plugins/developing.md).
