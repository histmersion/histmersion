# 0042. An agent hook refuses ad-hoc scripted file edits

- Status: accepted (owner, 2026-11-17)
- Date: 2026-11-29

## Context

Agents edit this repository. A throwaway `sed`, `perl` or `python` one-liner rewrites files without the exact-match
check of an editor tool and leaves nothing to review or run again. The owner decided (2026-11-17) that such rules live
in configuration, not in an agent's memory, because memory is forgotten mid-session.

## Decision

`.claude/hooks/deny-script-edits.sh` is a `PreToolUse` hook on `Bash` and `Monitor`. Hand edits go through the Edit and
Write tools, which fail unless the old text matches exactly; a mechanical multi-file rewrite is a tool committed to the
repository (such as `tools/refactor/`), reviewed and re-runnable. The hook denies:

- A. in-place editors: `sed -i` / `--in-place`, `perl` or `ruby -i` (`-pi`, `-i.bak`), `awk -i inplace`;
- B. inline interpreter code (python, node, ruby, perl) that writes files (`open(…, 'w')`, `write_text`, `os.replace`,
  …);
- C. A or B inside an untracked script the command runs (`.py .sh .rb .pl .js`); git-tracked scripts are allowed;
- D. shell redirection or `tee` into a source, config or doc file (`.scala .sbt .java .py .md .tsv .json .conf …`)
  outside the temporary directories (`/tmp`, `/private/tmp`, `/var/folders`); logs and scratch output stay allowed.

`tee` counts only as a command word (at the start, after a space or a pipe), never inside a name such as
`BuiltinGazetteers.scala`, which was once read as `tee` into `rs.scala`.

## Consequences

- Every file change an agent makes is either an exact-match edit or the output of a committed tool.
- The hook's cases are fixtures beside it (`deny-script-edits.cases.jsonl`); a new pattern adds a case.

## Code

`.claude/hooks/deny-script-edits.sh`, `.claude/hooks/deny-script-edits.cases.jsonl`.
