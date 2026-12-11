---
name: naming
description: Use when naming a Histmersion type, member, id or method.
---

# Naming (G9, G50, rule 5)

- **Namespaces, not prefixes:** a property of an entity is a member of its companion (`Approval.Kind`, `Source.Patch`,
  `User.Id`), never `ApprovalKind` beside `Approval`.
- **Names say what code does.** Where a comment seems needed, rename, extract or introduce a type.
- **`@main def` entry points are named unlike any type in their package** (case-insensitive filesystems).
