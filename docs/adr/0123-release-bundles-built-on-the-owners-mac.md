# 0123. Release bundles are built on the owner's Mac; CI builds the JVM bundles

- Status: accepted
- Date: 2026-12-27

## Context

M11 S6 designed next's release as an assembly in CI from two artifacts of one green `next` run: the native images
and a support artifact (kit, Maven repository, build records, licence inventory). Neither was ever produced in that
form, and since ADR 0117 CI cannot produce the first one: the server's image runs out of heap on a 16 GB runner
even at `-Ob`. The owner's Mac builds both images at full optimisation, one at a time, for the pre-push queue and the
nightly build of next.

The cut-over (rewrite/m12/runbook.md, T1 and T2) needs a macOS arm64 candidate it can install and rehearse, and a
candidate that runs without a native image: the fallback when a native build fails, and the owner's own plugins
without a relink. Master's bundle had `bin/histmersion-server-jvm` for the second.

The S6 validator also asked the kit's manifest for an SPI generation that `server/relinkKit` never writes, so it would
have refused every real kit.

## Decision

A release has a **variant** and an **origin**, both recorded in `release.json` and checked by the validator.

- **native**: both application images, linked and self-checked by `native.py build` from the release's commit. Only
  the owner's Mac builds it (origin `owner-mac`, which needs `HISTMERSION_NATIVE_HOST=owner-mac`, as `native.py
  build` does). Its `bin/histmersion-server-jvm` and `kit/` are the JVM fallback inside every native release.
- **jvm**: no native image. `bin/histmersion-server` is the JVM launcher (`server-jvm.sh`, the same bytes as
  `bin/histmersion-server-jvm`) over `kit/`, and `bin/histmersion` is `cli-jvm.sh` over the CLI's runtime jars in
  `cli-jvm/`. Any machine builds it: origin `owner-mac`, `ci` (only under `GITHUB_ACTIONS`) or `local` (a
  developer's candidate for a rehearsal, never published). The installer installs a jvm release in JVM mode whatever
  mode is asked, and takes any JDK of the kit's major before provisioning GraalVM.

`scripts/bundle/assemble.py collect` gathers one clean commit's built inputs where they were built: the kit, the
Maven repository, the CLI's jars, the native images with their evidence (refused unless the evidence names this
commit and these bytes), the build records written by `kit-common.sh`'s own `hk_write_build_record`, the licence
inventory, and the SPI generation, read from the server's `--plugins` inventory on the JVM as the relink pre-flight
reads it. `assemble` builds either variant from those inputs and the runtimes, validates it and writes the archive
with its `.sha256`. `stage` lays out the payload without runtimes for a smoke run.

`scripts/bundle/dependencies.py` derives the licence inventory from the exact class paths: the server's and the CLI's
native-image commands (the jars the images and the kit are built from), and sbt's export of the resolver's and the
web page's class paths. Each jar's licence comes from its POM (following parents); a jar built in this checkout is
first-party, AGPL-3.0-or-later, except the repackaged Stainless library (Apache-2.0). A jar it cannot attribute, or
one the licence classifier marks incompatible with the AGPL, refuses the release. A jar whose POM states no licence is
listed as such for review.

`scripts/bundle/release-local.sh <ref>` is the release on the owner's Mac: the producers through sbt, the native
path the queue proves (`native.py` check, prepare, trace, prepare with metadata, build), the runtimes (built, or
given), the inventory, collect, both variants assembled, optionally smoked beside the live install, and `SHA256SUMS`
over both archives in `target/release/<ref>/`. It refuses another platform, a JDK other than the pin, a missing Sloth
assembly and an unclean checkout before it builds anything.

`.github/workflows/bundle.yml` (on `workflow_dispatch` and `v*` tags, ADR 0031) builds and smokes the jvm release
for linux-x64 and linux-arm64, with no native image, and attaches the archives to a tagged release. The macOS
archives are uploaded by the owner from `target/release/<ref>/`.

## Consequences

The macOS release depends on the owner's Mac, as the native proof already does. A tag's GitHub release gets its
Linux JVM archives from CI and its macOS archives from the owner; nothing publishes a Linux native image until a
machine that can build one is added. A Linux user installs the JVM release; a local relink (`histmersion plugin
rebuild`) can still link a native server from its kit on a machine with the memory for it.

The validator no longer trusts a CI artifact's identity: it trusts the commit (a clean checkout at `HEAD`), the
native evidence and the recorded origin. A native release names its origin `owner-mac` and cannot be relabelled
without the validator refusing it.

## Code

`scripts/bundle/assemble.py`, `scripts/bundle/release_layout.py`, `scripts/bundle/dependencies.py`,
`scripts/bundle/release-local.sh`, `scripts/bundle/install-common.sh`, `scripts/bundle/install-build.sh`,
`.github/workflows/bundle.yml`, `scripts/bundle/tests/test_release.py`, `scripts/bundle/tests/test_release_local.py`,
`scripts/bundle/tests/test_jvm_preflight.py`, `scripts/bundle/tests/test_installers.py`.
