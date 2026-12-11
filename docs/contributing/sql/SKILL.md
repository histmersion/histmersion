---
name: sql
description: Use when writing SQL or a Magnum query in Histmersion.
---

# SQL (G58, G97)

- **Write `sql"…"` with bound parameters.** No String ever reaches SQL text.
- **Fragments compose by nesting:** `sql"$select WHERE $where"`, and lists with `.joined(sql" AND ")`. A dynamic part
  comes from a closed set of fragments.
- **Binding:**
  - Bind enums and newtypes through their `DbCodec` (`$id`): never `${id.value}`, never `s"$kind"`.
  - A number the planner must see is `n.literal`.
- **Deep time is an `int8range` of signed years.** The inclusive upper bound read back is `upper − 1`.
- **Geometry and arrays:** geometry crosses as WKT text. `text[]` columns are real arrays (`$list::text[]`), never
  joined strings.
- **Queries:**
  - `ORDER BY` ends with a unique key.
  - One fragment per projection.
  - No vocabulary literals.
