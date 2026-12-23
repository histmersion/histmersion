# 0080. A subscription plan serves only its owner, auto-ingest is opt-in, and review stops on churn that does not converge

- Status: accepted (decided 2026-10-15 and 2026-10-17; recorded from the retired `docs/research-model-providers.md`,
  `docs/research-process-managers.md` and `docs/research-review-convergence.md`)
- Date: 2026-12-23

## Context

The embedded agents can run on API keys or on a person's own subscription through a command-line runtime, and the
persistent managers drive reviews and watch for new literature without a person present. The owner approved the
managers' design on 2026-10-15 with decisions of their own, and changed the review's stop rule two days later. The
terms of a consumer plan set limits on how it may be used.

## Decision

- **A subscription plan is the owner's alone.** The `claude-code` provider stays in the code, off by default and not
  presented as a selling point; the setup docs present an API key as the way to run agents. A server reachable by
  other people must not spend the owner's plan on their requests, so a plan-backed model is refused when the server
  listens on a non-loopback address, unless the owner states that every client is themselves. API keys carry no such
  restriction.
- **A watcher's auto-ingest of legal open-access finds is opt-in** per research area, off by default, and capped per
  day (5 by default).
- **A review stops on omission churn only when it does not converge** (2026-10-17, replacing the rule of 2026-10-15
  that stopped on any churn). Churn is: every open MAJOR is a missing critique, **and** the article's open
  critique-checklist pairs did not go down over the configured number of no-progress runs. While the pairs go down,
  neither churn nor the open-MAJOR rule stops the article; the per-article run cap still does. A stopped item is
  logged as a task and can be reopened in one click.
- **After a fix, verify; do not re-review.** A second full panel finds a fresh set of MAJORs every time, half of them
  in text the fixer wrote, so only the reviewers that own a claimed fix check it.

## Consequences

- Running Histmersion for others needs an API key (or a local model); a plan cannot be shared by accident.
- Nothing enters the corpus unattended unless a person switched it on for that area.
- A review converges or stops for a reason a person can read, instead of looping on new omissions.

## Code

- `modules/automation/infra/src/main/scala/com/histmersion/domain/automation/models/PluginModelClients.scala` (the
  loopback refusal) and `modules/plugins/ai-cli`
- `modules/util/settings/config/src/main/resources/reference.conf` (`auto-ingest-per-day`, the review manager's
  `no-progress-runs` and `max-runs-per-article`)
- `skills/review-article/SKILL.md` (verify, do not re-review)
- `docs/user-guide/how-to/ai-providers.md`
