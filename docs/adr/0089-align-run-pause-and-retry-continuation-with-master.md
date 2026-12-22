# Align run pause and retry continuation with master

Status: accepted under D1's master-as-specification rule; corrects part of ADR 0087.

Master's RunCtx.attempts starts an execution with the stored attempt count and fresh local rejection feedback.
Its retry loop appends validation words while that execution continues. Stored attempt errors remain available
for detail and comparison, but a new execution builds its fresh user prompt. The replacement-holder contract now
checks this behavior rather than carrying a previous execution's rejection into the new prompt.

Master's Engine.execute lets cancellation and a stall decide settlement; a cooperative pause only stops
admission of the next step. It does not replace a final successful or failed result. Control settlement now
preserves that distinction: hard stops decide the outcome, and a requested-pause admission refusal becomes Paused,
while completion and genuine failure keep their result. The shared contracts cover both final code outcomes and
the final failed validation racing a pause. Terminal runs cannot be resumed to obtain another attempt.

No lifecycle proof, rule or frozen fixture is changed. The new implementation follows the observed master
behavior without copying its Scala code.
