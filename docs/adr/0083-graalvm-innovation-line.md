# 0083. GraalVM follows the innovation line, pinned by SHA-256

- Status: accepted (decided 2026-10-23; recorded from the retired `docs/research-build-speed.md` §5)
- Date: 2026-12-23

## Context

The native images were built with a GraalVM of the long-term JDK 25 line. A build-speed study compared it with the
innovation release of the time (CE 25.4) on the same machine, together with builder options.

## Decision

Histmersion builds with the newest **GraalVM CE innovation release**, pinned with its SHA-256 per platform in
`scripts/bundle/graalvm-pins.txt` and named in `.sdkmanrc`. Why: the binaries were 20 % smaller (server 210 → 168 MB,
CLI 87 → 69 MB) — less to download, install and relink — at the same build time and memory, and they start slightly
faster. An obstacle the newer builder raised is fixed at its cause, never with a builder flag that restores deprecated
behaviour (ADR 0035).

Not adopted, from the same study: the quick-build mode `-Ob` (not faster here, and a bigger, slightly slower binary),
and `--exact-reachability-metadata` (a strictness switch with no build-time effect).

## Consequences

- An innovation release gets no fixes once the next one is out, so the pin moves with each new one: the pins, the docs
  that name the version and a re-checked tracing-agent metadata run go in one commit.
- The innovation line ships no macOS x64 build, so an Intel Mac falls back to the prebuilt binary or JVM mode.

## Code

- `scripts/bundle/graalvm-pins.txt`, `.sdkmanrc`, `scripts/bundle/toolchain.sh`
- `project/enforcement/NativeImage.scala` (refuses any other JDK)
