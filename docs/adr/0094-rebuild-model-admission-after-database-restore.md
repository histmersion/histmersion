# Rebuild model admission after database restore

Status: accepted under Q2's durable accounting and Q3's restore fencing decisions.

A database replacement can reuse a run id while replacing all of its attempts. Retaining the previous admission
ledger would retain unrelated run history, global spending and reservation handles. Maintenance now invalidates
model admission inside its quiesced restore boundary, then rebuilds global history through the replacement
database's supplied transactor before run supervision resumes. Run caps are recovered from that database on
their next execution.

Invalidation blocks both metered and plan client issuance and refuses standings until recovery succeeds.
Configuration or history-read failure leaves admission closed with NotRecovered; ordinary settings refresh or
per-run recovery cannot reopen it. Replacing history clears reservations and included run-cap markers but keeps
the reservation sequence advancing, so a late handle cannot identify a new reservation after restore.

The real backup/restore test now warms the old ledger, restores a queue with a colliding run id, and checks that
global and run spending come from the replacement database. It also checks stale reservation settlement and
the existing process-stop and fresh-holder guarantees. Separate database and model tests cover failed recovery,
closed client issuance, unchanged reservations and successful reopening after history is read.
