# The integrity job and the owner's enforcement key (M0, 2026-12-04; key scope 2026-12-05)

What `enforcement.md` §8.2–§8.4 ask of the integrity job, how it is built, why it never ran before, and the owner's
steps.

## Who needs the owner's key (decided 2026-12-05)

The owner's security key never blocks a lane. Pull requests into `next` (and into any lane or feature branch) are
merged by the lanes on green checks, enforcement changes included: `integrity-base-rules` and
`integrity-base-canaries` run for every base, so a pull request cannot loosen the rules there either. The key is
needed only when a batch is integrated into `master`, the protected branch (at the cut-over and at each later
promotion): `integrity-signatures` then requires the owner's security-key signature on every commit of the batch that
touches an enforcement path (`.github/enforcement/paths`). For any other base it passes with a note, and
`ruleset-next.json` does not require it; `ruleset-master.json` does.

## Why it never ran

Since 2025-12-08 GitHub takes a `pull_request_target` workflow **from the default branch**, whatever the pull
request's base (GitHub changelog, "Actions pull_request_target and environment branch protections changes",
2025-11-07). The default branch is `master`; `integrity.yml` existed only on `next`, so GitHub never saw it
(`gh run list --workflow integrity.yml`: "workflow integrity.yml not found on the default branch").

The fix is the same file on the default branch: a pull request into `master` adds `.github/workflows/integrity.yml`,
byte for byte the copy on `next`. It triggers on pull requests into `next` and into `master`, and hands the script the
base branch's name (`integrity.sh` falls back to `GITHUB_BASE_REF`; with neither, the signatures are required). Everything it runs comes from
the pull request's **base** commit (`base/scripts/enforcement/integrity.sh`), so the copy on `master` is a thin
launcher that rarely changes; the copy on `next` is the reviewed source, and the one that counts once `next` becomes
the default branch. A change to it is made on both branches.

The job runs only for pull requests from this repository (`head.repo.full_name == github.repository`); a fork's pull
request gets no integrity result and cannot meet the ruleset's required checks.

## What it checks

Three jobs, each a step of `scripts/enforcement/integrity.sh` read from the base commit:

| job | what | fails when |
|---|---|---|
| `integrity-signatures` | into `master` only (any other base passes with a note): every commit of the pull request (`base..head`) that touches a path of `.github/enforcement/paths` carries an SSH signature that verifies against the base's `allowed_signers`, made by a **security key** (`sk-…`, ssh-keygen reports `ED25519-SK`/`ECDSA-SK`) whose `SHA256:…` fingerprint the base's `owner-fingerprints` lists | once the base names the key: an enforcement commit signed by any other key (the owner's everyday GPG key, a software SSH key even when listed, a security key not listed), or unsigned. Before that: a warning only |
| `integrity-base-rules` | the base's enforcement paths replace the pull request's (`overlay.sh`), then the format check, every suite (`scripts/enforcement/suites.sh all`: `testOnly *` in four fresh sbt processes, one per group of projects, the proof cache off) and the build canaries. The steps `base-rules-suites server`, `base-rules-suites others` and `base-rules-builds` split it into three jobs a workflow can run side by side: each overlays the base the same way, both suite shards compile every project, and `scripts/enforcement/suites.sh` (the base's) puts every suite in exactly one shard (`com.histmersion.server.*`, `com.histmersion.domain.catalogue.*` and `com.histmersion.domain.research.*` in one, everything else in the other) | the pull request's code breaks a rule the base has: a rule loosened in the same pull request does not help it |
| `integrity-base-canaries` | only when the pull request changes an enforcement path, in two runs. **The base judges the rules:** a worktree of the pull request takes the base's enforcement paths (`overlay.sh`: its `project/`, `build.sbt`, canary suite sources and scripts), keeping only the pull request's compiler plugin (`modules/enforcement-rules`) and its new compile canaries; the base's canary suite runs there under the base's build, over the base's canaries except `builds/`, so a pull request that edits `CanarySuite` to skip a canary or fakes its report in its own build changes nothing the judge reads. **The pull request's build:** the base's canaries are copied over the pull request's (its new canaries stay), then the pull request's own canary suite and the base's `build-canaries.sh` run on its tree, which judges the build rules, flags and verification settings in `project/` (a build that deliberately recognises a canary could still pass this run; the compiler rules cannot). In each run `canary-coverage.py` (the base's) requires, in the suite's JUnit report (sbt prints no line for a passing test) the build canaries' `ok` lines or the Stainless canaries' `[M-CANARY]` lines (whose task fails the suite's run unless each meets its verdict), a passing test named after each of the base's canary directories (`compile/<id>/<part>[/<case>]`, `capture/<name>/<part>`, `builds/<id>`, `verify/<id>`) | a base canary compiles, fails with another id, names a rule that no longer exists, or is no longer run: a rule was removed or loosened. Also when the pull request is not rebased on the base |

So:

- **A pull request cannot loosen the rules.** Its code meets the base's rules (`integrity-base-rules`), and its
  enforcement still fails every canary the base has (`integrity-base-canaries`), with or without the owner key.
- **A pull request into `next` that adds a rule passes** and a lane merges it: the base's canaries still fail, its own
  new canaries fail with their ids (the ordinary `build` job), and its code met the base's rules already. Into
  `master`, its enforcement commits also carry the owner's signature (before the owner key exists: a warning).
- **The previous lane's worry** ("it will by design fail every enforcement pull request, because it applies the base
  branch's rules") holds only for a pull request that mixes an enforcement change with code that **needs** it: a new
  project in the architecture table with its sources, a library added to an allow-list and used. Under the base's
  enforcement that code does not build. That is §8.2's intent ("the job fails it until the enforcement
  change is merged on its own"): such a change is split, the enforcement part first. A pull request that only adds
  or tightens rules is not affected, and neither is one whose code merely satisfies the new rules.

`scripts/enforcement/tests/integrity-test.sh` (run by `next.yml`'s `format` job) proves the signature cases with
throwaway keys: the everyday GPG key, a software SSH key listed in both files, and two "security keys" (a test double
of `ssh-keygen` reports two software keys as `ED25519-SK`, as it reports a FIDO2 key; no test machine has a token),
one listed and one only in `allowed_signers`. It proves which base needs them: into `next` or a lane branch an
everyday-key or unsigned enforcement commit passes, into `master` it fails and an owner-signed one passes, and with
no base branch named (neither argument nor `GITHUB_BASE_REF`) the signatures are required. It runs under an empty
global git configuration, so a developer's `gpg.ssh.program` does not bypass the test double. It also proves the coverage cases (a failed test, a path that only
prefixes another, a build canary that did not run) and the two early exits of `base-canaries` (no enforcement change;
not rebased). Over a test double of `sbt` that compiles nothing but reads the tree it runs in (which rules and build
rules are off, which canaries the suite skips, whether the build fakes the report), it runs `base-canaries` whole:
a pull request adding a rule with its canary passes; one turning a compiler rule off fails, and still fails when it
also edits `CanarySuite` to skip that canary or makes its build fake the suite's report (the cases the single run
over the pull request's own suite let through); one turning a build rule off fails.

`scripts/enforcement/tests/hook-test.sh` (the same job) runs the agent hook `.claude/hooks/deny-enforcement-edits.sh`
over its cases (`deny-enforcement-edits.cases.jsonl`): it refuses edits of the files that take effect only on
`master` (`ruleset-master.json`, `owner-fingerprints`, `allowed_signers`), of the hooks and of `.claude/settings.json`,
and allows a lane's edits of rules, canaries, `project/`, `build.sbt`, the architecture tests and the workflows.

## Merging into `next`: the merge job (owner decision 2026-12-14)

The merge queue below was never set up (its GitHub App was not created; #279 closed). Since 2026-12-14 `next` takes
pull requests through the coordinator's merge job instead:

- A pull request whose own required checks (`format`, `build`, `build-canaries`, `integrity-base-rules`,
  `integrity-base-canaries`) are green on its head lands without first being rebased and re-tested: the job runs
  `git signed-merge`, which replays its commits onto the current tip of `next`, signs them and pushes. The `next`
  ruleset lets the admin role bypass "checks on this exact commit" for that push; every other rule still applies.
- Only a pull request that conflicts with `next` goes back to its lane for a rebase. A lane never rebases just to catch
  up.
- `next`'s own CI runs on every push. While it is red, nothing lands until a lane fixes it.
- A stack of pull requests lands through its top: landing it lands every pull request below it.
- CI does not run on a draft, and marking a draft ready does not start it: open a slice ready when its CI should run, or
  close and reopen it.
- Agents never push to `next` by hand; the job is the only writer.

## Merging into `next`: the merge queue (decided 2026-12-05, not adopted)

Until 2026-12-05 a lane merged with `git signed-merge`, a fast-forward to the exact head CI had checked, and the
strict required checks made every other open pull request stale at each merge: the lanes blocked each other. `next`
now merges through GitHub's merge queue (the `merge_queue` rule of `ruleset-next.json`): a lane enqueues a green pull
request, the queue builds a merge group on the current tip of `next` (and on the entries ahead of it), the required
checks run on the merge group's commit, and the queue merges it with **squash**: one commit per pull request on
`next`, signed by GitHub's web-flow key, so `required_signatures` and `required_linear_history` still hold. The
strict "up to date" policy is off: the queue is what tests each pull request on the current tip ("Managing a merge
queue", GitHub Docs: the queue ensures the changes "pass all required status checks when applied to the latest version
of the target branch" and the pull requests ahead of them, and makes "require branches to be up to date"
unnecessary). The settings:

| setting | value | why |
|---|---|---|
| `merge_method` | `SQUASH` | GitHub signs the squash commit; a rebase would land unsigned copies, which `required_signatures` refuses |
| `grouping_strategy` | `ALLGREEN` | every entry's own merge group must pass, not only the group's last: each commit on `next` is a checked one |
| `max_entries_to_build` / `max_entries_to_merge` | 4 / 4 | the two lanes and a few slices each, without a queue of ten parallel 10-minute builds |
| `min_entries_to_merge` / wait | 1 / 5 min | a lone pull request merges as soon as it is green |
| `check_response_timeout_minutes` | 90 | `build` and `integrity-base-rules` take about 10 minutes; a check that never reports fails the entry |

Which commits land: the merge group's commit is the squash of the pull request on the tip; the queue moves `next` to
it once its checks pass. `master` is unaffected: a batch into it is still one snapshot commit of `next`'s tree, signed
with the owner's key ("The owner's flow for a batch into `master`"), whatever the shape of `next`'s history.

### How the queue's checks keep the integrity guarantee

The problem. `merge_group` runs a workflow **from the merge group's commit** (its `GITHUB_SHA` and `GITHUB_REF` are the
merge group's, "Events that trigger workflows", GitHub Docs), that is from the pull request being merged, not from the
default branch as `pull_request_target` does. A required check is matched by its context name and, optionally, by the
app that reports it (`required_status_checks[].integration_id`, "Repository rules" REST API; "the status check
context name that must be present on the commit" and "the optional integration ID that this status check must
originate from"). Every GitHub Actions job reports as the same app, and a workflow file may ask for
`statuses: write`; so a pull request that edits a workflow could, in its merge group, add a job named
`integrity-base-rules` that does nothing, or post a green status of that name with its own token. A reusable workflow
pinned to `@master` does not help: the caller, which is the pull request's file, decides whether to call it at all.

The design. The integrity checks are bound to a source only the default branch's workflow can speak for:

1. **A GitHub App of the repository's own, `histmersion-integrity`** (permission: commit statuses, read and write;
   nothing else), whose private key is a secret of the environment `integrity` only, and that environment's deployment
   branch policy admits the branch `master` alone. A job reaches an environment's secrets only when its ref passes the
   policy: a merge group's job runs on `gh-readonly-queue/next/…` and a `pull_request` job on `refs/pull/…`, so neither
   gets the key; `pull_request_target` and `workflow_run` run on the default branch ("Actions pull_request_target and
   environment branch protections changes", GitHub changelog, 2025-11-07: `GITHUB_REF` is the default branch and
   environment rules evaluate against it).
2. **`integrity.yml` runs from `master` in both cases.** For a pull request on `pull_request_target`, as before. For a
   merge group on `workflow_run` of the `next` workflow (`types: [requested]`): `next.yml` triggers on `merge_group`,
   and its run starts the default branch's `integrity.yml`, which judges that run's commit
   (`workflow_run.head_sha`, set by GitHub). The job `subject` resolves what is judged: for a merge group into `next` the
   base is the newest commit of `next` the merge group contains (`git merge-base origin/next <group>`), so every entry
   ahead of it in the queue is judged together with it, under `next`'s own enforcement. It accepts only runs of the
   `merge_group` event, from this repository, on a `gh-readonly-queue/next/…` or `gh-readonly-queue/master/…` branch.
   For a pull request the base is its base branch's tip when the run starts, fetched by the job, never the event's
   `pull_request.base.sha`: GitHub does not refresh that when the base branch moves (#298's reopen at 11:08 on
   2026-12-05 still carried `7da3e178c`, an hour after `next` had moved to `08fdccf5c`), so base-rules overlaid an
   enforcement older than the code it judged, and a rerun, which replays the payload, could never recover.
3. **The three integrity jobs are unchanged** (base checkout, `base/scripts/enforcement/integrity.sh`, the base's
   enforcement overlaid), and the job `integrity-report` then posts each job's result as the app's commit status on the
   judged commit: `integrity/signatures`, `integrity/base-rules`, `integrity/base-canaries`. It runs none of the pull
   request's code; it is the only job with the environment.
4. **`ruleset-next.json` requires `integrity/base-rules` and `integrity/base-canaries` from that app**
   (`integration_id`): a status of that name from any other source does not count ("Available rules for rulesets",
   GitHub Docs: "If the status is set by any other person or integration, merging won't be allowed"). The pull request
   needs them on its head to enter the queue (posted by its `pull_request_target` run), and the merge group needs them
   on its commit (posted by the `workflow_run` run).

What a pull request in the queue can still do, and why it does not matter:

- **Edit `next.yml`** (its merge group runs its own copy): it can make `format`, `build` and `build-canaries` lie, as
  it always could on `pull_request`. Those checks are the lane's fast feedback, not the guarantee:
  `integrity/base-rules` runs the format check, every suite and the build canaries again under the base's enforcement.
- **Rename `next.yml`'s workflow, break it, or drop its `merge_group` trigger**: the `workflow_run` never starts, the
  app posts nothing, and the queue fails the entry after the timeout. Every failure is closed.
- **Add a workflow named `next`**: it starts `integrity.yml` once more on the same commit, which judges it honestly.
- **Edit `integrity.yml`**: its copy in the merge group never runs for the queue (no `merge_group` trigger, and with
  one it would not hold the key); the copy that runs is `master`'s, changed only by the owner's merge.
- **Run code in a job of its merge group** (its `build.sbt`, its tests): the jobs hold a read-only token and no
  environment; GitHub-hosted runners are a fresh machine per job, so nothing reaches `integrity-report`'s.

Residual gaps, stated plainly:

- **The trust root is `master`'s `integrity.yml` and the environment's policy.** Anyone who can change either (an
  administrator; a commit on `master`) can change the guarantee. `master` today has only "Linear signed"; until
  `ruleset-master.json` is active, a workflow of any same-repository pull request that asks for `contents: write` can
  create a GitHub-signed commit on `master` through the API. This gap predates the queue (it holds for `pull_request`
  runs as well) and closes with `ruleset-master.json` at the cut-over.
- **Before the app exists**, `integrity-report` posts nothing (a warning), the old job-name contexts are what a
  ruleset can require, and those a merge group's own workflow could fake. Hence the order of the owner steps below:
  the app and its environment first, the ruleset with the queue last.
- **Not proven by GitHub's documentation, checked on the first merge:** that the queue's squash commits carry GitHub's
  signature (the rulesets "Linear signed" and `next: enforcement` require one on `gh-readonly-queue/*` and on `next`);
  and that `workflow_run` passes the environment's branch policy as `pull_request_target` does. Either failing is a
  closed failure: the entry is not merged.
- **`integrity-signatures` is not required on `next`** (unchanged); into `master` the owner's flow is unchanged.
- **Squash folds a pull request's commits into one**; their messages stay in the squash commit's body
  (`squash_merge_commit_message: COMMIT_MESSAGES`).

## A lane's flow (into `next`)

1. The lane opens its pull request (an enforcement change on its own), rebased on `next`, signed with the everyday key.
   `format`, `build`, `build-canaries`, `integrity/base-rules` and `integrity/base-canaries` go green on its head;
   `integrity/signatures` passes with a note (the base is not `master`).
2. Green, the lane enqueues it: `gh pr merge <n> --squash --auto --match-head-commit <the head it pushed>` (or "Merge
   when ready"; with the checks still running, `--auto` enqueues it once they pass). It does not rebase again for
   the queue and it does not `git signed-merge` into `next`: a direct push to `next` is refused. The queue re-runs the
   checks on the merge group; a failure there removes the entry, and the lane fixes the pull request and enqueues it
   again.
3. Code that needs an enforcement change goes in a second pull request, enqueued after the first is merged (the
   second's `integrity/base-rules` must see the first on `next`).

## The owner's flow for a batch into `master`

A batch is promoted as **one commit**: `master` plus `next`'s tree, signed with the enforcement key (one touch).
Re-signing `next`'s own commits would give `master` copies of them that `next`, which refuses a force push, could
never contain again; one snapshot commit keeps `next` untouched and `base..head` a single commit to check. In a
terminal of the owner's own, with the security key plugged in (touch it when it blinks):

```bash
git fetch origin
batch=promote-$(date +%Y-%m-%d)
commit=$(SSH_AUTH_SOCK= git -c gpg.format=ssh -c user.signingkey=$HOME/.ssh/id_ed25519_sk \
  commit-tree -S -p origin/master -m "Promote next at $(git rev-parse --short origin/next)" 'origin/next^{tree}')
git -c gpg.ssh.allowedSignersFile=<(git show origin/next:.github/enforcement/allowed_signers) verify-commit "$commit"
git push origin "$commit:refs/heads/$batch"
gh pr create --base master --head "$batch" --title "Promote next at $(git rev-parse --short origin/next)" --body ""
```

`verify-commit` must print `Good "git" signature for … with ED25519-SK key SHA256:…`. With every check green
(`integrity-signatures` included), the owner fast-forwards `master` to the checked commit:

```bash
git fetch origin && git merge-base --is-ancestor origin/master "$commit" && git push origin "$commit:master"
```

`integrity.sh` is read from the base commit: until `master` carries `scripts/enforcement/` (the first promotion, the
cut-over, brings it), the integrity jobs of a pull request into `master` have no script to run, and that first
promotion is trusted on the owner's review alone.

## Owner steps: the enforcement key (D4, decided 2026-12-04)

The enforcement key is a FIDO2 SSH signing key: `ed25519-sk`, **not resident** (nothing is stored on the token; the
key handle is a file on disk and is useless without the token), every signature needs a touch. The owner's everyday
GPG key, which agents sign with, does not count, and neither does any key that is not a security key.

1. **Create the key** (token plugged in; touch when it blinks):

   ```bash
   ssh-keygen -t ed25519-sk -C "histmersion enforcement" -f ~/.ssh/id_ed25519_sk
   ```

   Add `-O verify-required` only if the token already has a FIDO2 PIN. No `-O resident`.
2. **Its fingerprint and the allowed signers**, in a worktree of a new branch off `next`:

   ```bash
   git fetch origin
   git worktree add -b enforcement-key ../enforcement-key origin/next
   cd ../enforcement-key
   ssh-keygen -l -E sha256 -f ~/.ssh/id_ed25519_sk.pub | awk '{ print $2 }' > .github/enforcement/owner-fingerprints
   printf '%s namespaces="git" %s\n' "$(git config user.email)" "$(cat ~/.ssh/id_ed25519_sk.pub)" \
     > .github/enforcement/allowed_signers
   cat .github/enforcement/owner-fingerprints .github/enforcement/allowed_signers
   ```

   `owner-fingerprints` holds one `SHA256:…` line; `allowed_signers` one line, the principal (the e-mail), then
   `namespaces="git"`, then the `sk-ssh-ed25519@openssh.com AAAA…` public key.
3. **The bootstrap commit**, signed with the new key for this one commit:

   ```bash
   git add .github/enforcement/owner-fingerprints .github/enforcement/allowed_signers
   git -c gpg.format=ssh -c user.signingkey="$HOME/.ssh/id_ed25519_sk.pub" commit -S -m "Name the owner's enforcement key"
   git -c gpg.ssh.allowedSignersFile=.github/enforcement/allowed_signers verify-commit HEAD
   git push origin enforcement-key
   gh pr create --base next --head enforcement-key --title "Name the owner's enforcement key" --body ""
   ```

   `verify-commit` must print `Good "git" signature for … with ED25519-SK key SHA256:…` (the proof the key signs as
   the check expects). Into `next` the pull request needs no owner signature and merges on green; the key's files reach
   `master` with the next promotion, and from then on every promotion needs the token.
4. **GitHub**: Settings → SSH and GPG keys → New SSH key, key type **Signing Key**, paste `~/.ssh/id_ed25519_sk.pub`,
   so GitHub shows the token's commits as verified and the ruleset's required signatures accept them.
5. **The workflow on the default branch**: merge the pull requests into `master` that add
   `.github/workflows/integrity.yml` and make it trigger on pull requests into `master` too (see "Why it never ran").
6. **The integrity app** (once; see "How the queue's checks keep the integrity guarantee"), in this order:
   1. Organization `histmersion` → Settings → Developer settings → GitHub Apps → New GitHub App: name
      `histmersion-integrity`, no webhook (untick Active), repository permissions **Commit statuses: Read and write**
      only, "Only on this account". Create it; note its **App ID** and **Client ID**; generate a private key (a `.pem`
      download).
   2. Install it on `histmersion/histmersion` only.
   3. The environment, its branch policy before its secret:

      ```bash
      gh api -X PUT repos/histmersion/histmersion/environments/integrity \
        --input - <<< '{"deployment_branch_policy":{"protected_branches":false,"custom_branch_policies":true}}'
      gh api -X POST repos/histmersion/histmersion/environments/integrity/deployment-branch-policies \
        -f name=master -f type=branch
      gh secret set INTEGRITY_APP_KEY --env integrity --repo histmersion/histmersion < ~/Downloads/histmersion-integrity.*.pem
      gh variable set INTEGRITY_APP_ID --repo histmersion/histmersion --body <App ID>
      gh variable set INTEGRITY_APP_CLIENT_ID --repo histmersion/histmersion --body <Client ID>
      rm ~/Downloads/histmersion-integrity.*.pem
      ```

      The key is an environment secret, never a repository secret (a repository secret reaches every workflow,
      the merge group's included).
   4. Merge the pull request into `master` that brings this `integrity.yml` (the default branch's copy is the one that
      runs), then check on any open pull request into `next` that `integrity/base-rules` and `integrity/base-canaries`
      appear as statuses from `histmersion-integrity`.
7. **The rulesets.** On `next` (replacing the one-time POST of 2026-12-04, ruleset 28794170), squash allowed for
   the queue and its message kept, then the ruleset with the app's id filled in:

   ```bash
   gh api -X PATCH repos/histmersion/histmersion -F allow_squash_merge=true \
     -f squash_merge_commit_title=PR_TITLE -f squash_merge_commit_message=COMMIT_MESSAGES
   jq --argjson app "$(gh variable get INTEGRITY_APP_ID --repo histmersion/histmersion)" \
     '(.. | objects | select(.integration_id? == "INTEGRITY_APP_ID")).integration_id = $app' \
     .github/enforcement/ruleset-next.json |
     gh api -X PUT repos/histmersion/histmersion/rulesets/28794170 --input -
   ```

   Required checks: `format`, `build`, `build-canaries`, and `integrity/base-rules`, `integrity/base-canaries` from the
   app; the merge queue (squash, all green); linear, signed, no deletion, no force push, no bypass actors. The file names
   the app's id by the placeholder `"INTEGRITY_APP_ID"`, which the API refuses, so the file cannot be applied without
   it. On `master`, at the cut-over (its required checks come from
   `next.yml` and `scripts/enforcement/`, which `master` carries only from then on):

   ```bash
   gh api repos/histmersion/histmersion/rulesets -X POST --input .github/enforcement/ruleset-master.json
   ```

   The same, plus `integrity-signatures`.
