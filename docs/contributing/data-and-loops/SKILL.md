---
name: data-and-loops
description: Use when updating a record field, folding a collection, passing arguments, testing a type, or reaching for asInstanceOf in Histmersion.
---

# Data and loops (G19, G20, G66)

- **Lenses (Kindlings optics), never `.copy(`.**
- **A fold that allocates per element** becomes a `@tailrec` loop over plain parameters, building the result once.
- **Arguments of the same type are passed by name,** and so are Boolean literals.
- **No `asInstanceOf`, `isInstanceOf` or unchecked type patterns.** Redesign with typed adapters.
- **"At least one" is a `NonEmptyVector`.** Never `.head` on a collection that may be empty.
- **Immutability:** `final case class`, `val` and persistent collections. A `var` lives inside one method body only.
