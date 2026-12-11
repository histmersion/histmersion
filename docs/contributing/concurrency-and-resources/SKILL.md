---
name: concurrency-and-resources
description: Use when Histmersion code forks work, holds a resource (process, stream, temp dir, store handle) or shares mutable state.
---

# Concurrency and resources (G80–G82)

- **Direct style:** no effect monad (cats-effect, ZIO, `IO`). Ox, and only through `util.runtime`.
- **A fork lives only inside its scope.** Neither the scope nor a `Fork` escapes, and no `break` crosses threads.
- **Resources are lent in brackets, never returned.** A lent resource is not used after its bracket.
- **Shared mutable state is confined:** no `@volatile`, no `synchronized`, no `var` outside a method.
- **Capture and separation checking are on wherever they compile.** Fix code that fails them; don't defer the part.
