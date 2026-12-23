# 0034. Dependency versions follow the libraries built on them, and their quirks are met in one place

- Status: accepted
- Date: 2026-11-29

## Context

Several libraries are built against one another: tapir brings sttp, netty and apispec; Kindlings is built on a
jsoniter-scala and a Hearth version; sttp-ai shares tapir's stack. A version chosen alone can break a binary or a
macro, and some libraries behave in ways the code has to meet once, in one place.

## Decision

**Versions** (`project/Dependencies.scala`, `V`)
- tapir 1.14.1 is built with Scala 3.9, so the build compiles with Scala 3.10. sttp client4 is the version tapir
  1.14.1 is built with; apispec is what tapir 1.14 and sttp-ai 0.12 bring; sttp-ai uses the same tapir and sttp.
- netty: the server needs 4.2.21.Final or later for its security fixes (4.2.20 fixed two out-of-bounds reads in
  netty-buffer, among others). tapir-netty-server-sync 1.14.2 brings netty-all 4.2.21.Final itself, so the build
  pins no netty version and has no `dependencyOverrides`; `NettyVersionSuite` fails if a tapir change ever puts an
  older netty module on the server's class path.
- jsoniter-scala may be newer than the version Kindlings 0.4.0 is built on (2.42.3). Hearth is the version Kindlings
  is built on, and hearth-cross-quotes follows it.
- Flyway must be 11.20 or later, the first that knows PostgreSQL 18.
- The libraries that run in the native image are chosen for it: HikariCP (no reflection on the path the code uses,
  ADR 0036), sconfig (the Typesafe Config port, native-friendly), scribe (native-image-first logging, with its SLF4J
  bridge).
- The plugin resolver uses coursier's Java API (`coursier-interface`), one shaded jar.
- Magnum 2.0 nests an interpolated `Frag` into `sql""` and needs a `DbCodec` for every value (ADR 0036).

**Library behaviour met in one place**
- Chimp, the MCP server library, reads a tool's arguments with circe, while the records have jsoniter codecs.
  `ChimpJson` is the one place the two meet: a tool's input is read through its record's own codec, and a tool that
  takes raw JSON gets Kindlings' AST.
- jsoniter's plain read and write share one reader and writer per thread. A codec (a record read through raw JSON, a
  job's detail) calls `RawJson` from inside another read or write, so every read and write there uses the reentrant
  form.
- Kindlings derives its own instance for a vocabulary field when no given is in scope, spelt differently (an enum with
  parameters as an object), and nothing fails to compile. So every file of another module that derives a codec or
  schema imports `com.histmersion.api.VocabularyCodecs.given`.
- A recursive record (`Bucket`) takes its schema from its `derives` clause (`KindlingsSchema[Bucket]`), never from a
  typed `given Schema[Bucket]`: a typed given is visible in its own right-hand side, so the derivation finds it at the
  recursive field and the lazy val waits on itself for ever on first use (tapir's own `Schema.derived` hangs the same
  way). It is asked for as `Bucket.schema`.
- Inside the object of an opaque type the type is its representation, so the `Html` macro compares types by symbol:
  an implicit search there would take a `String` for an `Html`.
- slf4j-api 2.x finds its binding through ServiceLoader; with a 1.7-style binding it finds none, prints "No SLF4J
  providers were found" and drops every library log (Flyway, HikariCP, pgjdbc). The build ships scribe's SLF4J 2
  provider, and `LoggingSuite` holds it.

## Consequences

- A version bump of tapir, Kindlings or sttp-ai checks the versions that follow it here.
- A tapir downgrade, or a library that brings an older netty, fails `NettyVersionSuite` rather than shipping
  netty without the buffer fixes.

## Code

`project/Dependencies.scala` (`V`), `modules/server/src/test/.../server/NettyVersionSuite.scala`,
`modules/server/.../util/mcp/ChimpJson.scala`, `modules/json/.../util/json/RawJson.scala`,
`modules/api/.../api/VocabularyCodecs.scala`, `modules/api/.../api/library/Bucket.scala`,
`modules/api/.../api/Html.scala`, `modules/db/src/test/.../db/LoggingSuite.scala`.
