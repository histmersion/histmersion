---
name: editing-files
description: Use before changing files in Histmersion, especially when the same change touches many files.
---

# Editing files

- **Edit one exact site at a time,** or write a whole new file.
- **Never** `sed -i`, `perl -pi`, inline Python or Node writing files, shell redirection into a tracked file, or an
  untracked rewriter script.
- **A change across many files** is a Scalafix rule or tool under `tools/refactor/`, with fixtures. It is committed
  apart from its result.
- **Plan first:** a rule does what it can decide; by hand only what needs judgement. Report which files each part
  changed.
