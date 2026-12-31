# Current master approval records

`approval-records.txt` selects the four verbatim `approvals` rows from the three named sections in
`modules/server/src/test/resources/oracle/automation/runs/AgentEngineSuite.txt` on master
`f232071fa7072d3f20034f6d10282f415a25abc8`. The original file's SHA-256 is
`27d8c2a8d5c94cc23357435a9495dbb65b0b7a2f21075e1a71f3eb3347fc80d5`; the extraction's is
`4d7766ba50868f1191639ca5ad380f8b6f7ea5f023830e19e40b60cf31b71373`.

This is an extraction of recorded answers, not a new capture or a replacement for S0's frozen answer.
The current recorded rows omit `creator`. The same tests separately compare every column, including creator,
against the stronger S0 capture. All remaining columns agree between these references. Run and approval identifiers
and timestamps use the reference's existing `UUID`, `ID` and `TS` tokens. JSON object members are compared by
name; their order is immaterial. The creator projection omits absent outer fields, matching `StoredCreator.column`
and master's stored shape; nested agent nulls remain significant. Response arrays are never sorted.

The replay checks the manual and automatic source effects through the actual owner service, and the blocking
decision through durable engine reconciliation. It establishes the approval-row and decision-output projections;
it does not claim whole workflow, source-row or log-trigger equivalence.

The recorded race payload is the scripted `{"zz":1}`. The delivery replay uses an accepting effect fixture to test
that engine protocol. A separate test uses production `StoredProposals` and `ApprovalSettlement`: that corrupt
article-publication payload settles `failed`, retains its proposal, checkpoints a negative decision and applies no
continuation. This is the already accepted S8 corrupt-payload difference, not a rewritten approved answer.
