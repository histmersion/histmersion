# R0 pairing scope for the coordinator

The owner decided on 2026-12-07 (plan §2.3): preserve today's behaviour and correct the specification.
No further decision is requested by R0. R5 owns the corresponding edit of design/verification.md §3.1
and the cache-off proof and production bridge.

The unchanged `articles.txt` answers for `put walls` and `GET coverage of zr_walls` contain three directed
pairs: beta → alpha (`challenges`), gamma → alpha (`superseded_by`) and gamma → beta (`refutes`). Each
source occurs twice. A global one-to-one matching would discard relevant disagreements.

The finite checklist contract must enumerate each eligible canonical directed disagreement exactly once,
exclude self pairs, retain stable order and cover all eligible edges. A source may appear in several pairs.
Group edge kinds for a pair and preserve addressed-before-reasoned-before-open precedence. Mechanical
repair deduplicates `(prose unit, missing source)` candidates with the agreed eligibility conditions; it
is not global source matching. Text, name/year evidence and Markdown analysis stay outside verified code.
R5 must connect the actual production decision through its tested bridge and prove soundness, uniqueness
and completeness over the explicitly stated domain.

The judged pairing hit in `lint.txt` survives its named fix, which adds zero citations. That oracle does
not replace R4/R13's positive mechanical-repair tests, ambiguous/shared-name negatives or R5's proof.
No oracle answer or migration difference is changed by this clarification.
