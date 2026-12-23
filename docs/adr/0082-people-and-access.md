# 0082. People and access: four roles, no admin reading of others' notes, agents act as their starter

- Status: accepted (decided 2026-10-30; recorded from the retired `docs/research-multi-user.md`). Accounts are not built
  yet (#99); the rewrite reserves their seam (`Principal`).
- Date: 2026-12-23

## Context

The proposal for accounts asked eight questions with recommended answers. The owner accepted six and reopened two,
with the direction of the revised answer.

## Decision

Accepted as recommended:

- **2.** An admin cannot read other people's notes through the API. They can read the database, and People and access
  says so honestly.
- **3.** Roles are four, ordered; no per-topic or per-goal rights in the first version.
- **4.** Agents act as a person: a run records the account that started it (or the autopilot as a system actor), and
  its writes are checked against that account's role, so a contributor's runs cannot decide approvals.
- **5.** Bookmarks and notes are shared, later, only as an explicit "share with…" that copies a read-only view; never
  by changing their owner.
- **7.** Passwords: length at least 12 and no other composition rules (NIST SP 800-63B), a rate limit and a short delay
  per failed sign-in, and a lock-out that is logged but not permanent.
- **8.** No two-factor sign-in in the first version; TOTP can follow once accounts exist.

Reopened:

- **1 (anonymous reading)** must also work when the server is reached through Tailscale, not only on `localhost`. Trust
  is decided by an explicit list of networks, not by "loopback or not".
- **6 (the local CLI)**: making the local CLI sign in was rejected, because anyone running it as the same OS user can
  edit the `.conf` and the database directly anyway, so it protects nothing. The local CLI and MCP authenticate
  automatically, with no sign-in.

## Consequences

- Every request resolves to a principal (a person, an agent run on behalf of a person, a system job, or anonymous on a
  trusted network) from the first version, so accounts can be added without changing the operations.

## Code

- `rewrite/inventory/planned.md` §1 (the principal, the trusted networks, the local token file)
- #99 (accounts and sign-in)
