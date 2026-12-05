# Capabilities and capture checking

The owner (2026-12-04): "Add to plan: using capabilities vide
https://virtuslab.com/blog/scala/beyond-memory-safety-verifying-structured-concurrency-with-the-type-system ; using
them also for agentic work to keep it safe via https://github.com/lampepfl/TACIT ." This file is the first half: what
capture checking is, which compiler and flags it needs, and every capability of the design. The second half, the
application's AI agents under TACIT's model, is [`agents.md`](agents.md). Decision D12 is reversed accordingly
(`../README.md`).

## 1. What the sources say

**The blog post** (A. Warski, VirtusLab, "Beyond Memory Safety: Verifying Structured Concurrency with the Type
System", 24 Nov 2026) hardens Ox's `fork` step by step, each step a compile error for a class of misuse:

| step | signature | what no longer compiles | needs |
|---|---|---|---|
| 1 | `def supervised[T](t: Ox ?=> T): T`, `def fork(t: => Unit)(using Ox): Fork` | `fork` outside `supervised` | plain Scala 3 ("available today, not leveraging capture checking") |
| 2 | `trait Ox extends SharedCapability` | returning `() => fork(…)` from `supervised`: "Capability `contextual$1` outlives its scope" | `-language:experimental.captureChecking` on Scala 3.10.0 |
| 3 | `def fork(t: => Unit)(using ox: Ox): Fork^{ox}` | returning a `Fork` from the scope | the same |
| 4 | `def fork(t: ->{any.except[Control]} Unit)(using ox: Ox): Fork^{ox}` | `break` inside a fork (a `Label` is a `Control` capability) | the same; `import scala.caps.{any, Control, SharedCapability}` |
| 5 | `def fork(consume t: ->{any.except[Control]} Unit)(using ox: Ox): Fork^{ox}` | using a `var` in the parent after a fork took it | `-language:experimental.separationChecking`; the post used a nightly, but the product pin now supports it |

Its key statements, quoted: capture checking "allows tracking how values of 'interesting' types are retained in the
object graph"; it "is close to graduating from experimental status" and still "needs to be enabled with an explicit
compiler option"; "every value that captures a capability becomes a capability itself"; separation checking "is in an
earlier development stage" and conservative (it rejects using `x` after the fork is joined, which would be safe); Ox
"will become capture-checked once capture checking becomes stable" (so Ox 1.0.2, which the project uses, is not); in
VirtusLab's experiments on a larger codebase (Orca) "pointing the LLMs to the user manual was enough for them to use
the feature effectively". The post does not treat use-after-close of resources separately; the same escape rule
covers it (§3.2).

**The Scala reference** (docs.scala-lang.org, "Capture Checking", experimental): enabled per file with
`import language.experimental.captureChecking` or per project with `-language:experimental.captureChecking`;
"Both extensions are experimental, which means that details can still change"; the "How to use" page recommends a
nightly "for the latest features and fixes" and lists `-Vprint:cc`, `-Ycc-verbose`, `-Ycc-debug` for diagnosis. The
pages read do not say how types from libraries compiled **without** capture checking are treated, nor whether
`-experimental` is needed on a stable compiler; the M0 spike establishes both (§5).

## 2. Compiler, flags, versions

- **Compiler:** Scala `3.10.2-RC2`, pinned in `project/enforcement/Versions.scala`. Both capture and separation
  checking work on this pin without `-experimental`. No nightly compiler is needed or proposed (D16; owner decision
  2026-12-06; [`../spikes/safety.md`](../spikes/safety.md) §1–§3).
- **Flags:** `-language:experimental.captureChecking` remains in the projects of §6.
  `-language:experimental.separationChecking` additionally applies to compatible part kinds through
  `SeparationChecking` in `project/enforcement/Flags.scala`, to both main and test compilations. `LoadCheck` checks
  their evaluated compiler options against the generated policy at load. There are no per-file policy imports.
- **Separation checking is adopted where compatible.** It rejects overlapping exclusive inputs/outputs,
  use after an ownership-consuming call, and member vars in classes without `Stateful`/`Mutable`. E-MUTABLE stays:
  separation would allow a Stateful class's member var, while the application's rule forbids it. Keep atomic
  publication over immutable records. Unannotated Java state and Ox fork effects remain untracked; the flag does
  not prove race freedom, lifecycle correctness or safe publication.
- **Ownership syntax remains blocked by tooling.** Scalafmt 3.11.5 rejects `update def` and `consume` parameters.
  In particular `consume ref: Ref^` fails with ``identifier expected but ':' found`` (`ParseError=2`); its requested
  negative canary cannot enter the formatted source tree yet. Consuming fork APIs also need an explicit owned/shared
  design. Existing capture and transaction boundaries remain in force.
- **Safe mode is separate.** It is available on the pin, but does not imply separation checking, explicit nulls or
  fatal unchecked matches. This policy adds no safe-mode trust annotations and does not change the plugin SPI.
- **What cannot be used:** the `caps.unsafe` module (already E-SUPPRESS) and `@assumeSafe` (the safe-mode trust
  annotation, `agents.md` §3), each a compile error outside the one part the rule's definition names.

## 3. The capabilities of the design

Each is a class with a constructor private to the area that mints it (the TACIT library's rule: "capability classes
must not be constructible or extendable" by other code), handed to a block as a context parameter, and tracked by the
capture checker. Code below is a sketch in the syntax the blog and TACIT use; the exact spelling is settled by the M0
spike.

**Package and syntax (coordinator call, 2026-12-04, the owner may veto).** The classifiers and the transaction
capabilities live in `domain-kernel` (`com.histmersion.domain.kernel.capability`, `com.histmersion.domain.kernel.database`),
not under `com.histmersion.kernel`, which holds only the newtype trait, the boundaries and `kernel-verified`
(`kernel.md` §1). Until scalameta parses them, the sources use only `^`, `^{x}` and `->`; the `->{any.except[…]}` forms
below are the target. Meanwhile "no transaction in a fork" is `fork(body: => A)(using Scope, NotGiven[ReadTx])` and "no
I/O in a transaction" is `NotGiven[ReadTx]` on the `Io` entry points, each with its canary; a `break` across a fork is
the one escape not caught until the `except[Control]` form is allowed.

### 3.1 Classifiers

```scala
package com.histmersion.domain.kernel.capability

import scala.caps.{Classifier, SharedCapability}

trait Tx extends SharedCapability, Classifier          // a database transaction (ReadTx, WriteTx)
trait Io extends SharedCapability, Classifier          // files, processes, outbound HTTP
trait Authority extends SharedCapability, Classifier   // a principal's grant, an agent's tool grant
```

The blog's `Control` classifier ("a trait for any control-flow-related capabilities, such as `Label`") is the model:
`.except[C]` in a capture set excludes a whole class of capabilities at once.

### 3.2 Structured concurrency and resources (`util.runtime`, `runtime.md` §2)

Only `util.runtime` names Ox. It gives every other area its own scope capability with the blog's step-4 signature,
widened by one exclusion: a fork never captures a transaction, because a transaction is a connection bound to the
thread that opened it.

```scala
final class Scope private[runtime] (ox: ox.Ox) extends SharedCapability

def supervised[A](body: Scope ?=> A): A
def fork[A](body: ->{any.except[Control].except[Tx]} A)(using scope: Scope): Fork[A]^{scope}
```

Resources are lent in brackets whose resource type is a capability, as TACIT's `requestFileSystem(root)(op:
FileSystem^ ?=> T)` lends a `FileSystem` and its `access(path)` answers a `FileEntry^{fs}`:

```scala
def session[A](tool: Tool)(work: ProcessSession^ ?=> A)(using Processes): A        // util.process
def temporary[A](store: Store)(work: TemporaryDirectory^ ?=> A)(using Files): A    // util.storage
```

The implemented storage/process bridge is `files.directory(key)(work: Directory^ ?=> A)`: storage lends a native
directory only after checking it against the granted canonical root, and a process service takes that tracked
directory for its child lifetime. The JVM handle stays package-private inside util infra. Returning the directory
or a closure retaining it fails capture checking; see [ADR 0044](../../docs/adr/0044-scoped-process-working-directories.md).

A session, a directory handle, a stream or a closure over one returned from the bracket "outlives its scope": the
use-after-close of today's review (G80) is the same error as a fork escaping its scope.

### 3.3 Transactions (`util.database`, `persistence.md` §2)

`ReadTx` and `WriteTx` extend `Tx`. `Transactor.read`/`write` keep the shape of the blog's `supervised`, so a result
that captures the transaction (an `Iterator` over a cursor, a `LazyList`, a closure, the capability itself) does not
compile; the work may not capture an `Io` capability, so an HTTP call, a process or a file write inside an open
transaction does not compile either.

### 3.4 I/O (`util.storage`, `util.process`, `util.http`)

`Files` (per named store), `Processes` and `Http` extend `Io` and are minted once by the composition in `server`.
Model parts never receive one: their services run over ports, whose infra implementations hold the capability. A
model or surface definition with an `Io` capability in its signature is E-IO (`../enforcement.md` §5.6); a function
parameter of a model part's public method is a pure arrow (`->`) or names its capabilities (`->{…}`), never the
impure `=>` (E-PURE), so a rule given a callback knows it cannot do I/O.

### 3.5 Permissions (`operations`, `features.md` §5)

`Granted[P]` becomes a capability extending `Authority` (a sealed trait of one final class per permission, minted only
through factories whose macro admits the `operations` packages and test sources, `features.md` §5). The
registry lends it to the handler for the duration of one request: a handler that stores it in a longer-lived object,
returns it, or hands it to a fork that outlives the request does not compile. A background job never acts with a
person's grant; it gets its own `Principal.System` grant when it runs (E34).

### 3.6 Secrets (`kernel.md` §5)

`Secret[A]` follows TACIT's `Classified[T]`: `map` and `flatMap` accept only pure functions (`A -> B`), so a secret can
be transformed but not sent anywhere; `reveal` needs `Secret.Use`, minted only in `boundary-*` and in `util.http`'s
request signing (TACIT's `secretHeaders`: "sent to the allowlisted host but … never observable to agent code").

## 4. What capture checking replaces and what stays

| rule | before (ordinary types and the compiler plugin) | with capture checking |
|---|---|---|
| no escaping transaction result | `Detached[A]` evidence (no instance for lazy types) | the escape check; `Detached` is removed once the spike shows every `Detached` canary fails under capture checking alone |
| no nested transaction | `NotGiven[ReadTx]` | unchanged (capture checking does not express absence) |
| no I/O inside a transaction | `NotGiven[ReadTx]` on the I/O entry points | the work's capture set excludes `Io`; `NotGiven` stays on the entry points |
| resources lent, never returned | E-CLOSEABLE (no public method returning `AutoCloseable`) | the escape check on the bracket; E-CLOSEABLE stays for JDK types |
| forks only in scopes, no fork escapes, no `break` across threads, no transaction in a fork | E-THREAD (threads only in `util.runtime`) | the step-4 `fork` signature plus `.except[Tx]` |
| a grant only for its request | review | the escape check on `Granted[P]` |
| a secret cannot leak | no `Show`, codec, `CanEqual` | plus pure-only `map` |
| shared mutable state confined | E-MUTABLE | E-MUTABLE plus separation checking in compatible parts (§2); keep immutable records and atomics |

No rule loses its existing mechanism until a canary proves the capture-checked one catches the same code: the
canaries are the measure, not a reading of the documentation.

**Changed by the M0 spike (2026-12-04, `../spikes/capture-checking.md`, `../spikes/detached-notgiven.md`).** The
capture checker treats types of libraries compiled without it as pure: a `java.sql.Connection`, a plain `Iterator` or
an `ox.Ox` read from a capability leaves the lending block without an error. Therefore `Detached[A]` is **kept
permanently** (a positive list; records through their `Mirror`), not removed, and a new compiler-plugin rule
(E-CAPABILITY-MEMBER, proposed) forbids a capability class to expose a member of an untracked library type (the Ox,
Magnum, JDBC, netty and process handles stay private to the infra part that wraps them). The `except[Control]`,
`except[Tx]`, `except[Io]` signatures of §3 compile and their canaries fail as designed, but scalafmt (scalameta 4.17.3)
cannot parse `->{…}` or `.except[…]`; how to proceed is question Q1 of the M0 handoff. The web projects are
capture-checked (row 2 of §6 resolves to "on": a Laminar page with Kindlings codecs compiles and links under the flag).

## 5. The M0 spike: what must be true before the flag is on

1. A stable 3.10.x compiles every kernel project with `-language:experimental.captureChecking` and `-Werror`; whether
   `-experimental` is also needed, and what it implies, is recorded in an ADR.
2. The macro output of the libraries compiles inside capture-checked code: Kindlings and Hearth derivations, Iron
   refinements, Chimney transformations (with chimney-iron), Magnum's `sql"…"`, Tapir endpoint definitions, Laminar.
   A failure in Kindlings or Hearth is fixed upstream (`dependencies.md` §1); a failure in another library is an
   upstream issue and decides, for the parts that use it, whether they are capture-checked (decision D17).
3. How types of libraries compiled without capture checking (Ox, Magnum, pgjdbc, netty) are seen, and whether a value
   of such a type can smuggle a capability out of a scope: one canary per finding.
4. The bytecode of a project is the same with and without the flag (capture sets are types), so the native image and
   its metadata are unaffected; the "hello" native server and CLI of M0 are built with the flag on.
5. scalafmt and the Scalafix tooling parse `T^{x}`, `->{…}` and `?=>` over capabilities; a parser that cannot is a
   blocker reported upstream before the flag goes on (the formatting check runs on every compile).
6. Compile time of the kernel and of one area with and without the flag, recorded.
7. Every canary of §4 fails with the expected error under the flag, and compiles without it.

## 6. Which projects are capture-checked

| projects | capture checking | reason |
|---|---|---|
| kernel (`newtype`, `nonempty`, `domain-kernel`, `boundary-*` JVM), `operations`, `console`, `cli-kernel`, every `util.*` and area part (model, infra, wire JVM, surface, config), `server`, `cli` | **on from M0** | the capabilities of §3 live and are used here |
| `wire-kernel` and the wire parts on Scala.js, `web-kernel`, `web` | decided by the M0 spike: on if a Laminar page with the wire codecs compiles under it, otherwise off until it does (an enforcement change the owner signs) | Laminar's and scala-js-dom's interplay with capture checking is unknown |
| `plugin-api`, `plugin-testkit`, first-party plugins, `upstreams-*` | **off** until capture checking is stable | `plugin-api` is published to plugin authors, who would then have to compile with an experimental flag; the host's guard, grants and attenuated context (`plugins.md`) keep their authority bounded meanwhile |
| the verified parts (`kernel-verified`, `<area>-verified`) | **on** in the product compile; their Stainless check projects off | pure code passes it trivially; the sources hold no capture syntax, so the same text compiles under Stainless's compiler (`verification.md` §4.2) |
| `enforcement-rules`, the tool projects | off | compiler plugin and build tools |

### Separation policy (owner decision 2026-12-06)

The part-kind policy enables kernel, model, wire (JVM and Scala.js), surface, config, verified product compile,
boundary, runtime and client parts, including CLI and web. Compatible infra parts also gain the flag; the server remains deferred as listed below.
Plugin/SPI changes belong to the separate safe-plugin adoption; compiler-plugin, tool and third-party parts retain
their current policy. Stainless still compiles the same unchanged source text with its own compiler.

`SeparationChecking.deferred` records the parts whose library or byte-array boundary does not yet compile:

| parts | blocker |
|---|---|
| `library-infra`, `personal-infra`, `util-identity-infra`, `util-jobs-infra` | Magnum `DbCodec` derivation: `Found: (iArrays : Seq[IArray[Int]]); Required: Seq[Array[? <: Int]^{any.rd}]` (DbCodec.scala:729), then `Found: IArray[Int]^{any}; Required: IArray[Int]` (DbCodec.scala:633) |
| `boundary-db` | `DbCodec.cols` requires a capture-free `IArray[Int]`; the constructed value is `IArray[Int]^{any}`. JDBC `createArrayOf` also rejects `Array[AnyRef]^{elements.rd}` where its fluid argument requires no capture |
| `wire-kernel`, `wire-kernel-js` | Kindlings decoder output: `Cannot call update method update of _seen since its capture set {_seen} is read-only` (DecoderHandleAsCaseClassRule.scala:465) |
| `util-storage-infra` | fresh arrays passed to `String` and `Files.write`: `Found: Array[Byte]^{any.rd}; Required: Array[Byte]^{}`; content constructors require `IArray[Byte]` but receive `IArray[Byte]^{any}` |
| `util-process-infra` | `Scope.fork` result: `Capability fresh.rd outlives its scope`, followed by the same `Content` IArray mismatch |
| `util-http-infra` | sttp request body: `Found: Array[Byte]^{any.rd}; Required: Array[Byte]^{}`; response conversion has the same `Content` IArray mismatch |
| `util-http-model` | `Address` over `IArray[Byte]`: `IArray.map`, `take`, `slice` and constructors return `IArray[...]^{any}` where a capture-free `IArray` is required; its tests build addresses from fresh `IArray`s |
| `util-plugins-infra` | `Guarded` and `HostDownload` pass `bytes.iterator.toArray` (`Array[Byte]^{any.rd}`) to `String` and `MessageDigest.digest`, which require `Array[Byte]^{}` |
| `server` | Java crypto/Base64 operations require capture-free arrays but receive tracked `Material.bytes`; `SecureRandom.nextBytes` rejects `bytes.rd`; returning `Material(bytes)` retains `bytes`; asset handling through `Option.flatMap` reports `fresh.rd outlives its scope` |

Magnum and Kindlings compatibility canaries compile with capture checking alone and require their specific
separation diagnostics. If either starts to compile under separation, its test fails and prompts removal of the
deferral. No source file, symbol or line is exempted. Library derivations need upstream fixes; the byte-content
boundary needs a reviewed capture/ownership API before these parts can gain the flag. Existing behavior and
capture checking remain in force in every deferred part.

Compiler canaries also prove aliased mutable array input/output and an unmarked field var fail only when separation
is added to the generated part flags. E-MUTABLE is independently retained. The use-after-`consume` canary awaits
formatter support (§2); the spike records the compiler's refusal on this pin.

## 7. Risks the owner should know

- **Experimental.** Both sources say so; details "can still change". A compiler upgrade can change what is rejected;
  the canaries make such a change fail the upgrade PR instead of passing silently, and the pin moves only with them
  green.
- **Library support.** None of the libraries the stack uses is capture-checked today (Ox will be once capture checking
  is stable). The capabilities are ours, wrapping the libraries in `util.*`; the spike (§5.2–5.3) bounds what that
  leaves unchecked.
- **Tooling.** Formatter, Scalafix, IDE presentation of capture errors: §5.5.
- **Complexity.** The blog: "capture checking makes the type system more complex". The capabilities are confined to
  the kernel and `util.*` signatures; feature code mostly sees `using` parameters it already had (`WriteTx`,
  `Granted[P]`).
