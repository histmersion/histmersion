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
| `integrity-base-rules` | the base's enforcement paths replace the pull request's (`overlay.sh`), then the format check, every suite (`testOnly *`, the proof cache off) and the build canaries | the pull request's code breaks a rule the base has: a rule loosened in the same pull request does not help it |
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

## Merging

`git signed-merge` cherry-picks the pull request onto the base and signs the copies with the everyday key, so the
commits that land are not the ones the checks ran on. Today that is harmless: the checks ran on the pull request's
commits. With the rulesets of `.github/enforcement/ruleset-next.json` and `ruleset-master.json` active (required
checks, strict), a push of new SHAs that never ran the checks is refused; a merge then fast-forwards the branch to
the pull request's head when the head already contains the base (which the strict policy guarantees), keeping the
checked commits (and, into `master`, the owner's signatures). For `next` that change is to the owner's
`~/bin/git-signed-merge`, outside this repository.

## A lane's flow for an enforcement change (into `next`)

1. The lane opens the enforcement-only pull request, rebased on `next`, signed with the everyday key. `format`,
   `build`, `build-canaries`, `integrity-base-rules` and `integrity-base-canaries` go green; `integrity-signatures`
   passes with a note (the base is not `master`).
2. With every check green, the lane merges it itself (`git signed-merge`, or the fast-forward above). No owner step.
3. Code that needs the change goes in a second pull request, after the first is merged.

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
6. **The rulesets.** On `next`, once `signed-merge` fast-forwards (see "Merging"):

   ```bash
   gh api repos/histmersion/histmersion/rulesets -X POST --input .github/enforcement/ruleset-next.json
   ```

   Required checks: `format`, `build`, `build-canaries`, `integrity-base-rules`, `integrity-base-canaries`; linear,
   signed, no deletion, no force push, no bypass actors. On `master`, at the cut-over (its required checks come from
   `next.yml` and `scripts/enforcement/`, which `master` carries only from then on):

   ```bash
   gh api repos/histmersion/histmersion/rulesets -X POST --input .github/enforcement/ruleset-master.json
   ```

   The same, plus `integrity-signatures`.
