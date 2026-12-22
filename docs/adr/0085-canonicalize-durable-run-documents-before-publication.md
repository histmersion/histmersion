# Canonicalize durable run documents before publication

Status: accepted for M9 S7's storage-twin contract.

Parameters, checkpoint output, dry-write plans and run results use JSONB in the adopted database. A compact
encoder's output can therefore differ from the document read back, even though its typed value is unchanged.
The run owner now takes a document boundary and normalizes these values before writing either store. The journal
returns the normalized attempt it actually stores. A refused document leaves the run, observations and journal
unchanged inside the existing publication transaction.

The surface implementation reuses the established scratch JSON parser and normalizer: last duplicate member
wins, object members follow JSONB's byte-length/unsigned-byte order, decimal scale is retained, exponents are
expanded and strings retain their values. Kindlings still derives typed checkpoint codecs. The server composes
the boundary into production storage; the model has no JSON-library dependency and reads no configuration.

Document byte and integer/fractional digit limits live in reference.conf and reload through the graph. Their
defaults match the database's native bounds; configuring a larger limit cannot enlarge the database format.
Incoming and normalized bytes are bounded, so exponent expansion is checked before a large string is allocated.
Existing rows are not rewritten when a limit changes. This adds no schema change, codec implementation,
enforcement exemption or frozen-answer replacement.
