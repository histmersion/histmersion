---
name: services
description: Use when writing or changing a Histmersion service, its in-memory twin or its contract suite.
---

# Services (G16, G17, G42)

- **A service is a trait.** Its companion holds `private final class Implementation` (over a `Transactor`) and
  `final class InMemory` (over shared atomic state).
- **`InMemory` behaves exactly like the database version,** rollbacks and triggers included. It is not a mock; no
  mocking library.
- **One contract suite runs on both.** Tests seed state through the `InMemory` services themselves.
- **Every writing method takes the `Caller`.**
