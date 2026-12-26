# 0117. Lean native-image builder settings for CI's proof build only

- Status: accepted
- Date: 2026-12-25

## Context

CI's `native` job builds both images on a 16 GB, 4-core GitHub runner. next's server image already peaked at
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

## Decision

The owner decided (2026-12-25) that only CI's native proof build gets cheaper settings. Full optimisation stays.

- `NativeImage.nativeImageProofOptions` reads `HISTMERSION_NATIVE_PROOF`. It is empty when the variable is unset.
  `lean` adds `--parallelism=2 -J-XX:+UseParallelGC`. `quick` adds the same plus `-Ob`, the fallback the owner
  allowed if `lean` still runs out of heap. Any other value fails the build's load.
- The written native-image command (`nativeImageCommand`, `nativeImage`) is `nativeImageOptions` followed by these
  options. The relink kit still writes `nativeImageOptions` alone, so the kit and the release keep the full
  settings whatever the environment holds.
- The `native` job sets `HISTMERSION_NATIVE_PROOF=quick` for the step that writes the commands, and checks that both
  commands carry the options. It started on `lean`; on 2026-12-26 `lean` still ran out of the 12 GB heap once M9
  landed (89,432 reachable types), so the job moved to the allowed fallback. `native.py build` records the builder's options in each image's evidence file.
- `-J-XX:+UseParallelGC` restates the driver's default. It keeps the proof on ParallelGC if a later driver changes
  its default.

## Consequences

The CI proof build takes longer, because two threads do the work of four. With `quick`, the proof image is built at
`-Ob`, not the release's optimisation level: it still proves that the image links and that both binaries' self-checks
pass, while the kit and the release keep full optimisation. Changing the mode is a one-line change in the workflow.

## Code

`project/enforcement/NativeImage.scala` (`proofOptions`, `nativeImageProofOptions`), `.github/workflows/next.yml`
(the `native` job), `scripts/bundle/native.py` (`builder_options`), `scripts/bundle/tests/test_native.py`,
`scripts/bundle/tests/test_relink_kit.py`.
