---
name: functions-on-types
description: Use when writing a function or object in Histmersion — helper objects, utilities, top-level definitions, file layout.
---

# Functions on types (G3, G21, G27, G34, G49, G63)

- **A function about a type is a method of the type or a member of its companion.** It is an extension only where the
  type's module must not see the function's dependency.
- **No free-standing helper objects:** no `…Utils`, `…Ops`, `…Helpers`, `…Support`, and no plural-named objects. A
  closed set of strings is an enum.
- **One top-level type per file,** plus its companion, its alias and constraint, or a sealed hierarchy's cases.
- **Entry points are top-level `@main def`s.**
- **No side effects in object initialisers.**
