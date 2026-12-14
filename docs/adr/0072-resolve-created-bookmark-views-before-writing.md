# 0072 — Resolve created bookmark views before writing

Status: implemented locally in M7 S3.

The original picture bookmark POST returns the picture's current caption. The initial next controller
returned the bookmark's stored fallback title, so a picture with no supplied fallback appeared as its UUID
until the list operation resolved it. The native replay also found an unrecorded manual creator where the
original stored an unattributed REST creator.

`BookmarkService.addListed` returns the saved record and its resolved view. The existing `add` operation
projects that result to the record. PostgreSQL prepares descriptions for the incoming and possible existing
target before opening the write transaction, then rechecks the natural key and saves the record. Description
failure therefore publishes no write and does not require a second database connection while one is held.
The in-memory twin prepares the selected record's view before its compare-and-set update and retries when
the state changes. A shared law checks that description refusal preserves a new bookmark's absence and an
existing bookmark's label and timestamps.

The controller uses the resolved target and title. Its handler carries the authenticated caller surface
through the existing operation registry, and omitted attribution records that actual surface. The original
native POST replay checks the caption, target UUID, stored creator and every stored column except the new
bookmark id and origin; it retains the original clock and verifies unchanged media and owner state.

Bookmark insertion uses the existing `StoredCreator.column` boundary writer. It removes absent optional
JSON members in the same way as the original bookmark writer; the stored-row comparison retains the creator
document rather than normalizing away its fields.
