# Spike: GraalVM 25.6 (M0, #120)

Run on 2026-12-04, macOS ARM64.

- Release `graal-25.6.5.1` (24 Nov 2026), asset `graalvm-community-jdk-25i6-25.0.5.1_macos-aarch64_bin.tar.gz`,
  SHA-256 `19ef5175f18fe2a957a5ec4cc3dd263a164e88ae621cf80ee1c715ede72469f0`, equal to the release's `.sha256` file and
  to GitHub's asset digest. `release` file: `JAVA_VERSION="25.0.5.1"`, `GRAALVM_VERSION="25.6.5.1"`.
- Both M0 "hello" images build and run with it: the capture-checked Ox/transaction hello (17 s, 11,774,776 bytes; 25.5:
  18 s, 11,774,424 bytes) and the verified deep-time hello with the source-built Stainless library (14 s, 6,365,232
  bytes; 25.5: 15 s, 6,348,400 bytes). No metadata was needed for either.
- Not covered here (it is #120's own work and needs the full app): the server and CLI images, Sloth's patched lazy
  vals, the tracing-agent metadata, the bundle and smoke tests, the Linux and Linux ARM builds.

## Decision for the plan

No blocker: `next` can start on 25.6 (pins file, `.sdkmanrc` `java=25.6.5.1-graalce`, verified in SDKMAN's
DarwinARM64 listing on 2026-12-12, CI). The pin move is lane A's (the build skeleton), with #120's checklist.
