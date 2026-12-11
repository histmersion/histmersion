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
  - Every query that returns rows is sorted: `ORDER BY` is a total order ending with a unique key.
  - The order is exactly the one the `InMemory` twin gives by sorting the fetched rows: pick the collation and
    expressions so Postgres sorts as the twin's Scala ordering, and rely on that order (caps, pages, "first n").
    A contract case on both twins uses values where collations differ (case, accents, punctuation, non-BMP).
  - One fragment per projection.
  - No vocabulary literals.
