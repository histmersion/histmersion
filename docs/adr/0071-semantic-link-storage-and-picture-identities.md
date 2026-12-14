# 0071 — Store semantic links and contribute picture identities

Status: implemented locally in M7 S3; wire differences remain proposed in migration §6.

Semantic links are immutable create/delete records over a source filename and a closed relation/target
vocabulary. Their service owns transactions. It locks the source by stable identity, then checks the figure
and canonicalizes aliases through owner ports. The source lock serializes identical creates; the natural key
includes canonical source, filename, relation, target, region and notes. A repeated create retains id, UUID
and creator. A target need not already exist, preserving master's contract.

The media repository assembles explicit scalar tuple groups for every stored column. Unknown vocabulary or
unreadable creator JSON refuses the whole read. Existing foreign keys carry figure/source filename changes
and remove a deleted figure's links. The shared in-memory state performs those changes and records removal
identities in the same compare-and-set update. Source/finding referrers update incoming references and remove
them during source deletion in the owner's transaction. Referrer registration order preserves master's
reported column order. In memory, media changes are pure transformations applied with the source in one
atomic state update after every referrer admits the write. A later refusal publishes neither change and
does not overwrite an independently created link. PostgreSQL rolls back its transaction, including cascades
and tombstones. A deterministic callback interleaving checks both successful and refused rename cases.

Catalogue, library and research own their alias lookups. Media consumes their typed ports; it does not gain
an edge to a higher area or another area's repository implementation. Source row locking resolves current
aliases and locks the UUID, so a concurrent rename cannot leave a create using an obsolete citekey.

Picture bookmark identities are read in one metadata batch without image blobs. UUID, filename and optional
caption are separate from binary transfer. The personal registry contributes pictures alongside sources and
articles, retaining optional caption semantics and following identity fates. Figure renames retain the UUID;
conversion and source deletion expose the removed identity rather than a dangling live picture.

The shared contracts cover all five target kinds, numeric ordering, aliases, concurrent creates/deletes,
create/rename races, figure reconciliation, referrer rollback and picture lifecycle. The original media and
library checkpoints compare stored rows, owner effects and Markdown. Invalid relation input now refuses as
400 before SQL instead of master's unhandled 500; that difference remains explicit and unaccepted in §6.
