# Record provider failures with observed progress

Status: accepted under Q2's reservation and actual-accounting decision and D1's provider-pause behavior.

A provider can fail after earlier turns have used tokens and run tools. Returning only its problems discards
that observed progress from durable attempts even though admission already settled the earlier calls. ToolLoop
now offers an observed result containing the completed calls, usage and history alongside the original failure.
Its existing run API still returns the same provider problems to existing callers.

The durable model adapter records the failed attempt through the usual fence, then pauses with the original
provider problems without consuming another validation retry in that execution. A first-call or whole-runtime
failure has no invented usage; previously completed turns retain their actual usage. The step error uses the
same structured production error boundary as run settlement. The token bracket still revokes on exit.

This retains observed local usage under Q2; it does not claim that a failed remote request incurred no charge,
recover an unobserved provider response, or make external billing exactly once. Shared contracts exercise
provider pause, holder replacement and retry. Adapter and loop tests exercise partial usage and tool history,
initial failures and the whole-runtime refusal path.
