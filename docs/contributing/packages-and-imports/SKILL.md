---
name: packages-and-imports
description: Use when writing the package clause, imports or type references of a Histmersion Scala file.
---

# Packages and imports (G46, G47, G38)

- **Chained package clauses:** `package com.histmersion` on one line, then the file's own package as a second clause
  (`package domain.library.sources`). Never one dotted clause.
- **Imports are relative to the chain:** `import util.database.Transactor`, never with `com.histmersion.` repeated.
- **No fully-qualified names in code.**
- **Re-export with `export`;** never alias with `type X = …` or `val x = …`.
- **No type in a package root,** and no layer buckets (`db`, `files`, `values`).
