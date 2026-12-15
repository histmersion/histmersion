# 0074. Publish converted source bodies and figures together

- Status: implemented for M7 S8
- Date: 2026-12-15

## Context

M7 requires the library conversion path to publish media through its owning service.
The converter adapter previously retained an image count and discarded the image
contents. A body could therefore be stored without the figures it references.

## Decision

Carry prepared figures in the library conversion result. Decode each inline
payload and enforce the asset-upload byte cap before publication. Retain input
order, MIME and supplied dimensions, measure missing dimensions and sanitize names.
An invalid, empty or oversized payload refuses the complete result. Files
discovered from notes use the separate filename/MIME and media-cap selection policy.

`ConversionService` opens the ambient shared transaction and calls the library's
body writer and media's conversion replacement entry. The latter requires the
caller's `Granted.LibraryWrite`: replacing conversion figures is part of publishing
that source, including removal and hash-based reconciliation. Explicit media
operations continue to require their declared media grant. No additional grant is
minted or borrowed for conversion publication.

The worker receives the assembled publisher. A worker without one refuses a result
containing prepared figures before storing its body. Existing body-only workers
can continue publishing results without figures. Network and file preparation
finish before the shared transaction opens.

## Consequences

A failed figure write rolls back the converted body, original digest and figures.
An enclosing transaction can roll back the entire publication. Re-OCR reuses the
same path; a figure renamed with the same hash retains its identity and metadata,
and removed figures lose their display links. These decisions run through one
populated contract on PostgreSQL and memory.

Each accepted replacement retains the established source-touch effect, including
an empty batch. Its revision advances under a fixed clock as specified in ADR 0069.

This publication path does not discover files referenced by a source note's
`md_path`, acquire covers or select an illustration after ingest. Those remaining
M7 integrations use the same owning services and retain their own preparation
boundaries.
