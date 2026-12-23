# 0101. Decode agent attempts through Magnum tuples

- Status: accepted
- Date: 2026-12-21

## Context

Automation infrastructure keeps capture and separation checking enabled. Magnum 2.0.0 product
derivation expands code that fails separation checking, including for an empty product. The library
repository already reads its attempt projection through precompiled tuple codecs.

## Decision

Agent attempts and trace messages use the same design: a single SELECT projection per stored row,
nested tuples whose groups have at most four elements, and a named positional conversion into the
stored product. Writes bind identity, usage, observed metadata and optional metadata in precompiled
tuple groups of at most four fields. Trace writes bind the three groups of TraceRow.Tuple and
reuse its column fragment. PostgreSQL row expansion selects the bound groups into the INSERT's
scalar columns. JSONB documents retain their explicit per-column casts. Neither stored
product derives a row codec.

Chimney 2.1.2 does not flatten the nested tuple into the product. A standalone nine-field probe using
`((Int, Int, Int), (Int, Int, Int), (Int, Int, Int)).transformInto[Row]` reports that the source has
arity three and the target has arity nine. As authorized for this shape, `fromTuple` follows the
library's explicit field assignments.

## Consequences

The shared journal contract checks every projected field and
the nullable trace columns on both twins, including distinct token counts and trace positions.

The adopted error column contains an array of problem entries from migration V110. Its stored codec
lives in `domain.automation.stored`, the area-wide derivation scope. Validation text is written as a
`Stored.Unrecognised` entry and former entries are read in their stored order, without accepting
malformed documents or treating them as plain text.

## Code

- Automation infrastructure: `agents/PostgresStepRepository`, `agents/stored/AttemptRow`,
  `agents/stored/TraceRow` and `stored/Failure`.
- Server tests: `StepJournalContract`, run by both step-journal twins.
