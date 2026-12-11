---
name: shared-machine
description: Use before starting a heavy job, using a database in tests, or stopping processes on the shared development machine.
---

# The shared machine

- **Check free memory before every heavy job** (`memory_pressure`). Start only when free memory exceeds the job's peak
  plus a margin. Peaks:
  - a native bundle: about 11.5 GB;
  - `just test-it`: 10–11 GB;
  - the browser suite: 3–4 GB.
- **Test databases:** only on the test cluster (port 55473 or `just test-db`), and only names ending in `_test`. Never
  the live database.
- **Never `pkill`,** and never kill a process you didn't start.
- **Don't route around a refusal** by a hook, safety check or permission prompt. Ask the owner, or fix the hook with a
  fixture.
