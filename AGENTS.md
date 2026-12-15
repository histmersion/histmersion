# AGENTS.md — working on Histmersion `next`

Conventions for anyone (human or agent) changing the branch `next`, the re-implementation of Histmersion.
`CLAUDE.md` is a symlink to this file. The application that runs today lives on `master` and is the specification
(`rewrite/README.md`, principle 1): read it there, never copy its Scala code here.

The plan is `rewrite/`: `README.md` (principles, the owner's decisions D1–D25), `roadmap.md` (milestones, how lanes
work), `enforcement.md` (every rule and the mechanism that fails the build), `design/` (modules, kernel, capabilities,
verification, …), `inventory/` (what the current app does), `migration.md` (the live data).

## The one rule

A violation of the design fails `sbt compile` or `sbt test`. There is no suppression of any kind: no `@nowarn`,
`@SuppressWarnings`, `@unchecked`, `-Wconf` that silences, `scalafmt: off`, baseline, count, ratchet or allow-list a
change could extend. When a rule blocks a design you believe is right, stop and ask the owner in the milestone's
issue with a proposed rule change; never route around it.

## Where the rules live

- `project/enforcement/` — the build's enforcement plugin: the architecture table (every area and part, their edges),
  the library allow-lists per part kind, the known alternatives to Kindlings modules, the compiler flags, the
  migration pins. It generates every project; `build.sbt` declares none.
- `modules/enforcement-rules/` — `histmersion-rules`, the Scala 3 compiler plugin with the compile-time rules.
- `modules/enforcement-canaries/` — one source per rule that must fail with that rule's id.
- `modules/architecture/` — cross-project tests over the whole build.
- `.scalafmt.conf`, `.github/workflows/`, `.github/CODEOWNERS`.

These paths are the enforcement code (`rewrite/enforcement.md` §8, `rewrite/m0/integrity.md`). A lane may change them
on its branch, in an enforcement-only pull request into `next` (code that needs the change follows in a second one),
and merges it itself on green CI like any other. The integrity jobs make loosening impossible there:
`integrity-base-rules` runs the base branch's enforcement against the pull request's code, and
`integrity-base-canaries` runs the base branch's canary suite and build against the pull request's rules, so every
canary of the base must still fail. A rule can be added or tightened, never removed or loosened: when one of the two
jobs fails because a rule would be loosened, the lane stops and takes the proposed change to the owner in the
milestone's issue; it never routes around the job.

The owner's own files are not a lane's: `.github/enforcement/ruleset-master.json`, the enforcement key's
`owner-fingerprints` and `allowed_signers`, the agent hooks (`.claude/hooks/`) and `.claude/settings.json`. The hook
`deny-enforcement-edits.sh` refuses agent edits of them. The owner's security key signs only the batches promoted
into `master`: one snapshot commit of `next`'s tree (`rewrite/m0/integrity.md`, "The owner's flow for a batch into
`master`").

## Working in lanes

- Scala sources start with `package com.histmersion`, followed by a separate relative package clause,
  for example `package util.data.credits`.
- Under that root clause, project imports are relative, for example `import domain.kernel.grant.Granted`.
  Group project imports, third-party imports, Java imports and Scala imports in that order, with blank lines
  between groups and alphabetical ordering within them. Keep dependent imports after their providers.
  `tools/refactor/ImportConventions.scala --check` audits these written declarations; a successful compile
  does not establish import-style compliance.

- `.claude/settings.json` enables the agent plugins: `cellar`, `direct-style-scala`, and from `kubuszok/agent-skills`
  `hearth`, `kindlings`, `sbt-kubuszok`, `sbt` and `metals`. Drive sbt through its server (`sbt --client "a; b"`;
  the `sbt` plugin's guard refuses bare and batch sbt) and use the Metals 2 MCP server (`METALS_VERSION` in the same
  file; one per worktree) for symbol lookups, usages and compile errors instead of grep.
- One worktree and one branch per lane, one pull request into `next` per slice (CI does not run on a draft). Once its
  required checks are green on the head, the coordinator's merge job lands it: it replays the commits onto the current
  tip of `next`, signs and pushes them, without a rebase and re-test first. A lane rebases only when its pull request
  conflicts with `next`, and fixes `next` when it is red; nothing lands meanwhile. Lanes never push to `next` and never
  run `git signed-merge` themselves (`rewrite/m0/integrity.md`, "Merging into `next`: the merge job").
- Signed commits; imperative subject under ~72 characters; the why in the body. Code carries no comments: a
  decision goes in `docs/adr/`, a shortcut in an issue.
- Kindlings first (`rewrite/design/dependencies.md`): a gap in Kindlings or Hearth is fixed upstream, never worked
  around here.
- `sbt --server -batch <task>` (the thin client drops the caller's environment); `sbt "testOnly *"` bypasses sbt 2's
  result cache.
