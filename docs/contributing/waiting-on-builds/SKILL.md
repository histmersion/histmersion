---
name: waiting-on-builds
description: Use when running any long command (build, tests, native image, bundle) and waiting for it to finish.
---

# Waiting on builds

- **Never wait for text in a build's output** (`until grep`, `tail -f | grep`, loops waiting for sbt to print). sbt
  skips unchanged work, so the text may never appear.
- **Wait on the process instead:** foreground with a timeout, or background with a notification. Then read the exit
  code.
- **Log first, filter second:** `cmd > log 2>&1`, then grep the finished log.
- **Anything that waits has a timeout.**
