---
name: push-gates
description: Use before every git push to histmersion/histmersion (a public repository).
---

# Push gates

Run these in order and stop at the first failure:

1. `gitleaks git --no-banner --log-opts="origin/<base>..HEAD" .` must exit 0. Inspect every finding.
2. Scan the added lines (`git diff origin/<base>..HEAD | grep '^+'`) for e-mail addresses, home-directory paths,
   private host names and tokens. There must be none.
3. Only then push. Never chain a push after a scan without checking its exit code.
