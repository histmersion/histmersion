# Recover run budgets from durable attempts

Status: accepted under Q2's reservation and actual-accounting decision.

A resumed run must not receive a fresh token or USD budget after its engine or server is replaced. Production
run clients now read the journal's run-specific spending projection before returning a client. Recovery counts
all recorded model attempts, including failed attempts, using configured billing identity, weighted cache reads
and stored USD cost. It never reprices historical USD. Plan steps claim neither run tokens nor USD, as the owner
decided for S6; a metered step with zero stored cost still counts its tokens. Unreadable or unpriced history
refuses execution rather than admitting it with an empty history.

Admissions seeds history for each newly included run cap atomically once. Repeating recovery preserves existing
reservations and settlements, while updating the cap permits the budget increase supplied by resume. The same
weighted-token function serves current settlement and recovery. Each run has independent cap keys; a fresh
server rebuilds them from durable attempts.

The model laws cover weighting, historical cost, plan exclusion, unreadable identities, repeated recovery,
reservations and raised caps. Both storage twins exercise production run clients over failed and completed
attempts: an exhausted budget refuses before dispatch, repeated recovery does not double count, a raised budget
admits, and a fresh admission ledger recovers the original refusal. This does not make an external call and its
later checkpoint atomic or claim exactly-once billing.
