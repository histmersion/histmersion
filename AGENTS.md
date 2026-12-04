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

These paths are the enforcement code (`rewrite/enforcement.md` §8): a change to them is a design change, signed by
the owner's enforcement key, and the integrity job runs the base branch's enforcement against every pull request.

## Working in lanes

- One worktree and one branch per lane, a draft pull request into `next` per slice, merged signed and linear when CI
  is green.
- Signed commits; imperative subject under ~72 characters; the why in the body. Code carries no comments: a
  decision goes in `docs/adr/`, a shortcut in an issue.
- Kindlings first (`rewrite/design/dependencies.md`): a gap in Kindlings or Hearth is fixed upstream, never worked
  around here.
- `sbt --server -batch <task>` (the thin client drops the caller's environment); `sbt "testOnly *"` bypasses sbt 2's
  result cache.
