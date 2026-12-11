---
name: newtypes
description: Use when a Histmersion signature, field or variable holds a String, Int, Long or Boolean, or when calling .value or building a newtype from a runtime value.
---

# Newtypes (G1, G2, G44, G45, G52, G55)

- **Every concept is an Iron newtype:** `type X = X.T` with `object X extends Newtype[Base, Constraint]`. Never a raw
  primitive or a bare refined type. A constraint is optional (`Pure`).
- **The raw value is touched only in the companion or a boundary** (SQL, HTTP, JSON, CLI, DOM, config, processes, the
  plugin SPI), preferably through a lifted type class.
- **A newtype from a literal is fine anywhere.**
- **Missing operations go on the newtype or its companion,** never as code that unwraps it.
- **A `Pure` newtype's `option`/`either` never fails.** `Ordering` and `CanEqual` come from `Newtype`.
- **Same role, same type:** duplicates merge into entity-parameterised types (`CreationTimeOf[Run]`). Different roles
  get different types (G4).
