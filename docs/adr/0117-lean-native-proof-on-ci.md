# 0117. The native proof moves from CI to the owner's Mac

- Status: accepted (amended 2026-12-26: CI no longer builds the images)
- Date: 2026-12-25

## Context

CI's `native` job built both images on a 16 GB, 4-core GitHub runner. next's server image already peaked at
12.85 GiB RSS at `-J-Xmx12g`. With the M9 stack (PR #722), the builder took 719 s for the analysis and then stopped
at `[3/8] Building universe` with `OutOfMemoryError: Java heap space`. The 12 GB heap is 77 % of the runner's memory,
so there is no room to raise it.

`nativeImageOptions` (`--no-fallback`, `-J-Xmx12g`) are shared by the CI proof and the relink kit, which the owner's
48 GB Mac and the release bundle link with.

The GraalVM documentation on the build output (Build resources) says that the builder uses every available processor,
up to 32 threads, and that `--parallelism` sets the count: "Use fewer threads to reduce load on your system as well as
memory consumption (at the cost of a slower build process)". The CI runner gives it 4 threads.

The documentation does not name the builder's own garbage collector. The driver's source (`NativeImage.HostFlags`,
`defaultMemoryFlags`) shows that it already starts the builder with `-XX:+UseParallelGC` ("native image generation is
a throughput-oriented task") and `-XX:GCTimeRatio=9`, which allows 10 % of the time for GC and, as the source says,
also reduces peak RSS. G1 would add remembered-set memory outside the heap, which is the wrong trade on a runner
that is short of memory.

The first decision (2026-12-25, below) gave CI's proof build cheaper settings: `lean`, then `quick` (`-Ob`). On
2026-12-26, with M9 in, even `quick` ran out of heap in the analysis on the runner (about 11 GB used of a 10.9 GB
maximum, PR #760). next stayed red on that job alone, and the merge job lands nothing but fixes while next is red.

## Decision

The owner decided (2026-12-26) that the native proof is built on the owner's 48 GB Mac, not on CI:

- `next.yml` has no `native` job. The cheap checks it ran first stay on CI as the `native-scripts` job:
  `native.py check` (the legacy-metadata refusal) and the Sloth cache and JVM verification tests of
  `scripts/bundle/tests/test_native.py`. The Sloth assembly, the image builds and the `native-linux-x64-<head>`
  artifact are gone from CI.
- The owner's local pre-push queue builds both images, one build at a time on the machine, at full optimisation
  (about 12 GB), for a branch whose changes touch the server, the native metadata, the build or the plugin SPI and
  host, and runs both binaries' `--self-check` before the branch is pushed. (The figure was 12 GB when this was
  decided; the heap is now 16 GB, below.) A failure fails the queue item. It uses
  the path the CI job used (`native.py prepare`, `trace`, `prepare --metadata`, `build`); `native.py build` runs
  only in CI or where `HISTMERSION_NATIVE_HOST=owner-mac` is set, which the owner's queue and nightly job set and a
  lane does not.
- A nightly job on the same Mac builds `origin/next`'s images and runs both self-checks.
- The merge job does not treat a native build as part of next's state: next's state is the `next` workflow's
  result, which no longer holds one.
- The relink kit and the release still build natively, at full optimisation, with `nativeImageOptions` alone.
- The builder's heap is `-J-Xmx16g` (owner, 2026-12-26). At 12 GB the server image's builds on the Mac peaked at
  about 11.6 GiB and spent about 70 % of their time in garbage collection, and one ran out of heap. Only the Mac,
  one build at a time, now builds with these options: the queue, the nightly job and the owner's relink.

The proof modes of the first decision stay in the build:

- `NativeImage.nativeImageProofOptions` reads `HISTMERSION_NATIVE_PROOF`. It is empty when the variable is unset.
  `lean` adds `--parallelism=2 -J-XX:+UseParallelGC`. `quick` adds the same plus `-Ob`. Any other value fails the
  build's load.
- The written native-image command (`nativeImageCommand`, `nativeImage`) is `nativeImageOptions` followed by these
  options. The relink kit still writes `nativeImageOptions` alone, so the kit and the release keep the full
  settings whatever the environment holds. `native.py build` records the builder's options in each image's
  evidence file.

No workflow sets `HISTMERSION_NATIVE_PROOF` any more, and the Mac builds without it.

## Consequences

A pull request's CI no longer proves that the images link. The proof is the Mac's pre-push build for the changes
that can break it, and the nightly build of next for the rest. Native evidence in an acceptance ledger names the
local build (head, log) instead of a CI job URL. The Mac's build runs at full optimisation, the settings the kit and
the release use, so it proves more than the `-Ob` proof did. A machine with less memory than the Mac cannot take
over the proof without the lean modes, which stay available for that.

## Code

`project/enforcement/NativeImage.scala` (`proofOptions`, `nativeImageProofOptions`), `.github/workflows/next.yml`
(the `native-scripts` job), `scripts/bundle/native.py` (`builder_options`), `scripts/bundle/tests/test_native.py`,
`scripts/bundle/tests/test_relink_kit.py`.
