---
name: testing
description: Use when writing or running Histmersion tests, or re-recording snapshots and oracles.
---

# Testing (G17, G98, G103, G125, B4, B8)

- **Every pure function gets a test** that needs no database.
- **Tests run on `InMemory` services.** Contract suites run on both twins.
- **No sleeping tests:** inject a clock.
- **Database suites:**
  - A skipped database suite fails the run.
  - They run only against `*_test` databases on the test cluster.
  - HTTP smoke tests use port 0.
- **Tests must be meaningful.** A bug found by hand gets the test that would have caught it.
- **Re-recording:** snapshots and contracts are re-recorded only on purpose (`HISTMERSION_UPDATE_*`), and each
  re-record is listed in the PR with its diff check.
- **Performance is measured at real volumes.**
