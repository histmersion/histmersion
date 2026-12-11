---
name: libraries
description: Use when adding or choosing a dependency for a Histmersion part, or when a library allow-list refuses one.
---

# Libraries

- **Kindlings first.** Where Kindlings or Hearth has a module for a concern, use it, with no alternative. A gap is
  fixed upstream, never worked around (draft the issue for the owner).
- **Adding a library to an allow-list is the owner's decision.**
- **What each kind of part may use:**
  - **wire and boundary parts:** JSON and codecs (boundary-json may use Kindlings jsoniter derivation);
  - **infra parts:** database libraries;
  - **model parts:** data transformation only (Chimney): no codecs, no I/O;
  - **upstream, plugin and Calibre parts:** the Kindlings JSON AST only, no derivation.
- **Every version lives in `project/enforcement/Versions.scala`.**
- **A new dependency** carries its native metadata and `THIRD-PARTY.md`, and nothing AGPL-incompatible.
