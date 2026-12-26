# 0103. Child processes start from a minimal environment

- Status: accepted
- Date: 2026-12-23

## Context

The security review (finding M3) found that every program the server starts (the AI command-line
runtimes, calibredb, sqlite3, the converter, pg_dump) inherited the server's whole environment:
`HISTMERSION_API_KEY`, `HISTMERSION_DB_PASS`, the acquisition and provider keys. A runtime whose model may
run `env` sends them to its provider. The owner decided on 2026-12-23 that child processes get a minimal,
explicit environment.

## Decision

- The launcher (`util.process`: `Streamed`, `Service`, `ProcessSession`) narrows the environment a
  `ProcessBuilder` copies to `Service.Name.passed` (PATH, HOME, the user and shell, the locale, TZ, the
  temporary folder, TERM, and the Windows system variables) before it applies the launch's own changes.
  What a program needs beyond that is given explicitly: `Put` (a value the host renders, such as
  `CODEX_HOME`, `PGPASSWORD`, `HISTMERSION_RUN_TOKEN`) or, for the AI runtimes only, `Streamed.Change.Keep`
  of a name the operator lists in `histmersion.plugin-host.runtimes.inherit` (an administrative setting),
  for example `OPENAI_API_KEY` for codex with `use-api-key`.
- `Keep` is host-internal; the plugin SPI is unchanged (a plugin still only puts or removes variables), so
  a plugin cannot ask for a variable of the server's environment.

## Consequences

- `use-api-key = true` on the Claude Code or codex runtime passes the provider key only when its name is
  in `plugin-host.runtimes.inherit`.
- `StreamedSuite` holds a launched program to the passed names, the kept ones and its own puts;
  `LaunchingProcessesSuite` holds a bounded command to the passed names and its puts.
- The bundled PostgreSQL's supervisor (`util.data.cluster.Supervisor`, ADR 0118) launches `initdb`, `pg_ctl`
  and `pg_isready` as bounded commands: they, and the cluster `pg_ctl` starts, see only the passed names and
  `PROJ_DATA`; the superuser's password reaches `initdb` as a scratch file, never the environment.
