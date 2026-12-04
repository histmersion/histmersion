# The integrity job and the owner's enforcement key (M0, 2026-12-04)

What `enforcement.md` §8.2–§8.4 ask of the integrity job, how it is built, why it never ran before, and the owner's
steps.

## Why it never ran

Since 2025-12-08 GitHub takes a `pull_request_target` workflow **from the default branch**, whatever the pull
request's base (GitHub changelog, "Actions pull_request_target and environment branch protections changes",
2025-11-07). The default branch is `master`; `integrity.yml` existed only on `next`, so GitHub never saw it
(`gh run list --workflow integrity.yml`: "workflow integrity.yml not found on the default branch").

The fix is the same file on the default branch: a pull request into `master` adds `.github/workflows/integrity.yml`,
byte for byte the copy on `next`. It still triggers only on pull requests into `next`. Everything it runs comes from
the pull request's **base** commit (`base/scripts/enforcement/integrity.sh`), so the copy on `master` is a thin
launcher that rarely changes; the copy on `next` is the reviewed source, and the one that counts once `next` becomes
the default branch. A change to it is made on both branches.

The job runs only for pull requests from this repository (`head.repo.full_name == github.repository`); a fork's pull
request gets no integrity result and cannot meet the ruleset's required checks.

## What it checks

Three jobs, each a step of `scripts/enforcement/integrity.sh` read from the base commit:

| job | what | fails when |
|---|---|---|
| `integrity-signatures` | every commit of the pull request (`base..head`) that touches a path of `.github/enforcement/paths` carries an SSH signature that verifies against the base's `allowed_signers`, made by a **security key** (`sk-…`, ssh-keygen reports `ED25519-SK`/`ECDSA-SK`) whose `SHA256:…` fingerprint the base's `owner-fingerprints` lists | once the base names the key: an enforcement commit signed by any other key (the owner's everyday GPG key, a software SSH key even when listed, a security key not listed), or unsigned. Before that: a warning only |
| `integrity-base-rules` | the base's enforcement paths replace the pull request's (`overlay.sh`), then the format check, every suite (`testOnly *`, the proof cache off) and the build canaries | the pull request's code breaks a rule the base has: a rule loosened in the same pull request does not help it |
| `integrity-base-canaries` | only when the pull request changes an enforcement path: the base's canaries are copied over the pull request's (its new canaries stay), then the pull request's own canary suite and build canaries run; `canary-coverage.py` requires, in the suite's JUnit report (sbt prints no line for a passing test) the build canaries' `ok` lines or the Stainless canaries' `[M-CANARY]` lines (whose task fails the suite's run unless each meets its verdict), a passing test named after each of the base's canary directories (`compile/<id>/<part>[/<case>]`, `capture/<name>/<part>`, `builds/<id>`, `verify/<id>`) | a base canary compiles, fails with another id, names a rule that no longer exists, or is no longer run: a rule was removed or loosened. Also when the pull request is not rebased on the base |

So:

- **A pull request cannot loosen the rules.** Its code meets the base's rules (`integrity-base-rules`), and its
  enforcement still fails every canary the base has (`integrity-base-canaries`), with or without the owner key.
- **A pull request that adds a rule passes** once its enforcement commits carry the owner's signature: the base's
  canaries still fail, its own new canaries fail with their ids (the ordinary `build` job), and its code met the base's
  rules already. Before the owner key exists it passes with a warning.
- **The previous lane's worry** ("it will by design fail every enforcement pull request, because it applies the base
  branch's rules") holds only for a pull request that mixes an enforcement change with code that **needs** it: a new
  project in the architecture table with its sources, a library added to an allow-list and used. Under the base's
  enforcement that code does not build. That is §8.2's intent ("the job fails it until the owner merges the
  enforcement change on its own"): such a change is split, the enforcement part first. A pull request that only adds
  or tightens rules is not affected, and neither is one whose code merely satisfies the new rules.

`scripts/enforcement/tests/integrity-test.sh` (run by `next.yml`'s `format` job) proves the signature cases with
throwaway keys: the everyday GPG key, a software SSH key listed in both files, and two "security keys" (a test double
of `ssh-keygen` reports two software keys as `ED25519-SK`, as it reports a FIDO2 key; no test machine has a token),
one listed and one only in `allowed_signers`. It also proves the coverage cases (a failed test, a path that only
prefixes another, a build canary that did not run) and the two early exits of `base-canaries` (no enforcement change;
not rebased).

## Merging

`git signed-merge` cherry-picks the pull request onto the base and signs the copies with the everyday key, so the
commits that land are not the ones the checks ran on. Today that is harmless: the checks ran on the pull request's
commits. With the ruleset of `.github/enforcement/ruleset-next.json` active (required checks, strict), a push of new
SHAs that never ran the checks is refused; `signed-merge` must then fast-forward `next` to the pull request's head
when the head already contains the base (which the strict policy guarantees), keeping the checked commits and the
owner's signatures. That change is to the owner's `~/bin/git-signed-merge`, outside this repository.

## The owner's flow for an enforcement change

1. An agent opens the enforcement-only pull request, rebased on `next`, signed with the everyday key. `format`, `build`,
   `build-canaries`, `integrity-base-rules` and `integrity-base-canaries` go green; `integrity-signatures` is red.
2. The owner reviews the diff, then re-signs the pull request's commits with the enforcement key, in a worktree of the
   branch, with the security key plugged in (one touch per commit):

   ```bash
   git fetch origin
   git rebase --exec 'git -c gpg.format=ssh -c user.signingkey=$HOME/.ssh/id_ed25519_sk.pub commit --amend --no-edit -S' origin/next
   git log --format='%h %G? %GK %s' origin/next..HEAD
   git push --force-with-lease=<branch>:<old head sha> origin <branch>
   ```

3. With every check green, the pull request is merged (an agent may run `git signed-merge`).
4. Code that needs the change goes in a second pull request, after the first is merged.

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

   `verify-commit` must print `Good "git" signature for … with ED25519-SK key SHA256:…`. The pull request's
   `integrity-signatures` only warns (the base names no key yet): this is the one enforcement commit trusted on review
   alone. From its merge on, every enforcement commit needs the token.
4. **GitHub**: Settings → SSH and GPG keys → New SSH key, key type **Signing Key**, paste `~/.ssh/id_ed25519_sk.pub`,
   so GitHub shows the token's commits as verified and the ruleset's required signatures accept them.
5. **The workflow on the default branch**: merge the pull request into `master` that adds
   `.github/workflows/integrity.yml` (see "Why it never ran").
6. **The ruleset** on `next`, once `signed-merge` fast-forwards (see "Merging"):

   ```bash
   gh api repos/histmersion/histmersion/rulesets -X POST --input .github/enforcement/ruleset-next.json
   ```

   Required checks: `format`, `build`, `build-canaries`, `integrity-signatures`, `integrity-base-rules`,
   `integrity-base-canaries`; no bypass actors.
