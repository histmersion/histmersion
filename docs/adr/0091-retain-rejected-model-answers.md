# Retain rejected model answers

Status: accepted under D1's master-as-specification rule.

Master retains a decoded answer on a failed validation attempt so comparison can inspect what was rejected.
Only a completed attempt is replayable. The model bracket now supplies the original decoded answer's checkpoint
encoding when validation rejects it; the journal keeps it on the failed attempt. An undecodable response keeps
null output and its trace, while a successful validation stores the checked answer.

The production adapter test exercises decoding failure, semantic rejection, successful validation and replay
in one sequence, checking the recorded outputs and feedback. The shared store contract retains a rejected object
across replacement holders, then retries it rather than replaying that failed checkpoint. No stored schema,
public contract or enforcement setting changes.
