# 0035. The native images are built by a task of our own, and the code avoids what native-image and the JDK break

- Status: accepted
- Date: 2026-11-29

## Context

Both binaries are GraalVM native images built from sbt 2. No native-image plugin is published for sbt 2 (plugins there
are Scala 3 `_sbt2_3` artifacts). sbt 2 caches task results, and a native image lacks parts of the JVM a library may
reach for: reflection over declared fields, class-path scanning, some JNI libraries. JDK 25 changed some defaults the
code depends on.

## Decision

**The build** (`project/NativeImage.scala`, `project/plugins.sbt`)
- `nativeImage` is a small task of our own that runs GraalVM's `native-image` directly over the module's `Runtime`
  class path: the server's first-party plugins are its runtime dependencies, and `% Provided` jars (chimney-iron) stay
  off it.
- `nativeImage` and `writeClasspath` are `Def.uncached`. The file each writes is not the task's result, so a cache hit
  skips writing it: a restored CI cache once reported `nativeImage` done and no binary existed (bundle.yml,
  2026-09-25). sbt 2.1 warns that `target` is no cache input.
- `writeClasspath` writes the Runtime class path to `target/classpath.txt`, so the application runs under the tracing
  agent directly, with no sbt classes in the collected metadata.
- `HISTMERSION_NATIVE_XMX` caps the builder's heap (a JVM size such as `12g`); by default there is no cap. The server
  image needs more than 9 GB of heap, and a smaller cap only fails with `OutOfMemoryError`.

**What the code avoids at run time**
- Configuration is read on a platform thread (the main thread), never an Ox virtual thread: under native-image the
  environment read uses GraalVM's `StackValue`. The server reads it eagerly on the main thread at start.
- Configuration is reference.conf, the user file and the environment's `${?ENV}` overrides, never
  `ConfigFactory.load()`, which folds every system property into HOCON: dotted keys such as `io.netty.allocator.type`
  then collide and break sconfig under native-image. That is why the server can set that property.
- netty's pooled allocator mishandles `ByteBuf` reference counts under native-image, so the server sets
  `io.netty.allocator.type=unpooled` before netty starts.
- HikariCP is configured on a no-argument `HikariDataSource` and handed a constructed `PGSimpleDataSource`, the two
  shapes with no reflection in them. `HikariDataSource(config)` copies the config through
  `HikariConfig.class.getDeclaredFields()`, which is empty under native-image, so the pool started with a null
  DataSource and died on an NPE; given a JDBC URL, Hikari looks the driver up through `DriverManager`/`ServiceLoader`.
  This is the shape, not reachability metadata papering over a missing agent run.
- Flyway's class-path scanning does not work in a native image: the migrations are enumerated by the build-generated
  `db/migration/index.txt`, which works everywhere.
- The JDK's `KeychainStore-ROOT` reads the macOS roots on the JVM, but its JNI library (`libosxsecurity`, which needs
  `libjava`) is not in the native image: `UnsatisfiedLinkError`, measured with GraalVM 25.0.1. The trust store takes
  the operating system's roots from `security find-certificate -a -p <keychain>`, which prints the same roots as PEM
  and works in both.
- Time zones come from the JDK's own tzdb (`lib/tzdb.dat`, embedded by native-image). The build excludes
  `scala-java-time-tzdb`, a Scala.js time-zone database that scribe's perfolation drags onto the JVM class path and
  whose `java.time.zone.TzdbZoneRulesProvider` GraalVM 25.4's builder refuses there. Zones are not optional (pgjdbc
  sends the default zone on every connection; HTTP dates parse through the zone rules), so `--self-check` resolves a
  few zones with known offsets on both sides of a DST change, and a binary linked without the data fails the check
  rather than the first query.
- A generated plugin registers the fields Scala 3 lazy vals keep their value in (`<name>$lzy<n>`): a native image
  reaches them through a `VarHandle`. The generated classes have one each (the plugin's `configReader` and the
  derived reader in every config companion); the compiler numbers the fields of one name through the source file, in
  the order they are written.

**JDK 25**
- Native binaries print a `sun.misc.Unsafe` (or native-access) warning on stderr, before any output. The tools that
  read the CLI's help merge the streams and match the Usage block anywhere, or drop the `WARNING:` lines.
- JDK 25's CLDR gives `en_PL` a decimal comma. A size written into a Markdown API response is wire data, not UI, so
  `humanBytes` never follows the default locale ("2.5 MB" on every machine).

## Consequences

- A cached build never reports a binary it did not write.
- A library change that brings back reflection, scanning or a JNI path fails at start or at `--self-check`, not at
  the first request that reaches it.

## Code

`project/NativeImage.scala` (`nativeImage`, `writeClasspath`), `project/plugins.sbt`,
`modules/config/.../config/AppConfig.scala` (`load`), `modules/server/.../server/Main.scala`,
`modules/db/.../util/database/Db.scala` (the pool builder), `modules/db/.../util/database/Migrate.scala`,
`modules/plugin-host/.../pluginhost/OutboundTls.scala`, `modules/core/.../domain/HttpPolicy.scala` (`Keychains`),
`modules/server/.../server/TimeZoneCheck.scala`, `modules/cli/.../cli/PluginTemplate.scala` (`nativeMetadata`),
`tools/check_skills.sh` (`resolves`), `tools/gen-cli-docs.sh` (`help_of`), `modules/core/src/test/.../BackupSuite.scala`.
