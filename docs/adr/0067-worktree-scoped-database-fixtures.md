# Database fixtures scoped to a worktree

Date: 2026-12-12

## Decision

Database fixtures derive their database and query-role identities from the full
suite name and the fixture class's code location. Different worktrees
therefore use different scratch databases even when they run the same suite.
The location is hashed and is never placed in a database identifier.

A suite name retains its existing case-insensitive identity. A short ASCII
prefix and sixteen hexadecimal digest characters keep the
database name below PostgreSQL's 63-byte identifier limit, with `_test` retained
at the end. The digest includes the original suite name, so sanitizing or
shortening a prefix does not merge distinct fixture identities. Scripted setup
and cleanup derive the same identity within the worktree.

## Evidence

The S11 broad server run observed a fixture connection terminated by an
administrator command and another fixture database that had just been dropped.
The helper previously used one fixed name per suite across all worktrees.
Name tests cover stable identities, distinct worktrees, long/non-ASCII inputs
and distinct suite names sharing a sanitized prefix. The affected source-referral
and subject-service suites pass with isolated fixture names.
