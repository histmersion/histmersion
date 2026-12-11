---
name: stored-data
description: Use when adding a migration, a table, a stored JSON column or a lifecycle/status column in Histmersion.
---

# Stored data (G83–G85, G91, G93, G95, G102)

- **Migrations:**
  - Plain SQL, numbered in sequence; each new one names its owner.
  - An applied migration is never edited: it is pinned by hash.
- **Stored JSON:** every stored JSON column has its own shape, decoded without fallback.
- **Vocabulary columns** carry a CHECK of the enum's wire values.
- **A lifecycle column changes only through `transition(from, to)`,** with a compare-and-set write.
- **Concurrent edits can't overwrite each other:** every patch or put carries a revision, and a conflict answers 409.
- **Integrity:** polymorphic links can't dangle, and `jobs` is a sealed ADT.
- **The user's data must survive every change.**
