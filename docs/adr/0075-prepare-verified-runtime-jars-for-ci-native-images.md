# 0075. Prepare verified Runtime jars before CI builds native images

- Status: accepted
- Date: 2026-12-21

## Context

M11 S2 must patch dependency lazy vals before linking both applications, while the owner's memory rule forbids
local native-image builds. The existing build exports commands over `Runtime / fullClasspathAsJars`. S2 may change
the native workflow, but cannot change the enforcement build or architecture graph.

The owner's S2 brief says, “No local native-image build” and “Everything you can prove on the JVM you prove in tests.”

## Decision

The supported image route is the required `native` job in `next.yml`. It exports both application commands, exits
sbt, prepares copied jars with the pinned Sloth assembly and verifies them with `SlothVerify.java`. It traces the
JVM self-checks on those prepared classpaths with the pinned GraalVM, then attaches the consolidated output through
a cache pass that verifies the jars again. It builds both images sequentially and runs each binary's `--self-check`.
The builder rechecks the tracing output's digest before linking. The post-Sloth JVM trace exercises rewritten code;
the local server trace registered `moduload.Priority$`, which the unpatched trace had not registered.
`scripts/bundle/native.py build` refuses execution outside GitHub Actions. No local image build is part of S2.

The preparation preserves Runtime classpath order and source jars. Its content-addressed cache includes the input,
Sloth assembly, verifier and ordered hierarchy digests. A cached output must match its recorded digest and passes
verification again. Only verified copies receive receipts and an exported prepared command. The verifier restores
invalid patched classes from their original jars, then verifies them again; unresolved classes and a changed class
inventory fail. Such restoration remains visible in the verification output.

`native.py check` accepts one consolidated metadata file per module that owns native metadata and refuses legacy
split files recursively, including agent output directories. Preparation also checks our metadata bytes in Runtime
jars against the source files. Third-party jars retain their upstream metadata. `native.py trace` generates one
consolidated file using the pinned tracing agent and the exported Runtime jar classpath, without sbt on that
classpath. `--merge-from` retains previously exercised paths when regenerating a module's metadata. A self-check
trace proves only that startup closure; M9's final application paths still need their own reachability evidence.

Application entry points guard eager configuration loading on the main platform thread. The server selects an
unpooled allocator before Netty initializes, uses NIO, and checks the actual allocator and channel classes. Both
self-checks resolve JDK tzdb offsets in winter and summer, including Kathmandu's non-hour offset. The server also
requires its web assets, build id and every indexed migration. Storage owns classpath resource reads and closes
their streams. Checks need no running server, database or credentials.

## Consequences

JVM suites cover startup threads, resources, configuration, transport, metadata refusal, Runtime jar metadata,
cache invalidation and verification failures. The workflow records the checked-out head, binary digests, Sloth
input/output identities, tracing output and each binary's self-check output. Native acceptance comes only from
that exact-head CI job after the coordinator pushes the branch and opens its PR; local JVM checks are separate
evidence. The M11 ledger records results and outstanding native evidence.

## Code

`scripts/bundle/native.py`, `scripts/bundle/SlothVerify.java`, `.github/workflows/next.yml`,
`util.runtime.Startup`, `util.storage.Files.resource`, server `Serving.selfCheck`, CLI `NativeCheck.run` and both
application entry points.
