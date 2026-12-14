# Retain duplicate figure write effects and source revisions

Date: 2026-12-14

An accepted additive upload retains each existing figure through the repository's normal
conflict-safe insert attempt. The attempt must affect zero rows; an unexpected insertion
refuses the transaction. Existing identity, bytes, metadata and provenance remain intact.
The adopted statement trigger still records the media-map invalidation once per transaction,
including an upload whose figures already exist.

Skipping persistence for every retained figure lost that invalidation. The original source
write checkpoint exposed the missing ordered `map_changes` record on the duplicate upload.
The replay now compares each generated checkpoint, retaining group, weight, multiplicity and
order while excluding only the generated map-record id. Tombstones and refusal snapshots are
also checked.

Media's source touch advances the source timestamp by at least one database microsecond.
It uses the offered clock value when later, otherwise the stored value plus one microsecond.
The in-memory source owner and PostgreSQL source-facts adapter implement the same rule.
This gives repeated accepted uploads a fresh revision with a fixed or backward-moving clock.

The source service contract checks repeated touches on both twins and collations. The original
HTTP write replay checks whether each source touch occurred against the generated master
checkpoints, without requiring volatile wall-clock timestamps to equal the injected clock.
The restored-copy writer additionally compares ordered map-event deltas and source-touch
behavior, while retaining all existing map records and tombstones.
