---
name: native-image
description: Use when adding or upgrading a dependency, or when a Histmersion native-image build or binary fails.
---

# Native image (G122)

- **No reflection in our code.** Logging is scribe (no reflective backend). Netty runs unpooled, over NIO.
- **After adding or upgrading a dependency,** run the app under the tracing agent with the pinned JDK, and commit the
  module's single `reachability-metadata.json`. Never the legacy split files.
- **Native metadata is generated, or verified against the class path.**
- **The JDK pin** (`.sdkmanrc` and the GraalVM pins file) moves in one coordinated commit.
