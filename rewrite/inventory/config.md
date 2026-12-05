# Configuration: 28 sections, 703 settings

Source: `modules/server/src/test/resources/contract/settings.json` (the settings page's contract: every key with its
section, kind, documentation, default and whether it needs a restart), `modules/config/src/main/resources/reference.conf`,
`docs/user-guide/reference/configuration.md`; master `4bbd94b98`.

Precedence: environment (`HISTMERSION_*`) > the user config file (`histmersion.conf`, in the UserConfig location, with a
`.bak` on every write) > `reference.conf`. Kebab-case keys; every port, URL, limit and UI default is a key (AGENTS.md
"Configuration: no constants in code"). Plugin settings live under `plugins.<id>.*`; first-party plugins also read the
host paths listed in `plugins.md`. Secrets are references (`value:`, `env:`, a vault plugin). Settings edited from the
web page are written to the user file; `config watch` reloads on change and rebuilds only the components a key
concerns (the hot graph, ADR 0040); some keys need a restart (`restartable`).

| section | keys | examples |
|---|---:|---|
| - [ ] server | 7 | host (list of bind addresses), port, public-url, request-timeout-seconds, shutdown-grace-seconds |
| - [ ] db | 5 | url, user, password, pool.max, instance-lock-check-seconds |
| - [ ] converter | 11 | url, timeout-seconds, seconds-per-page, seconds-per-page-quality |
| - [ ] corpus | 1 | dir |
| - [ ] backups | 6 | dir, pg-bin-dir, timeout-seconds, request-wait-seconds, keep |
| - [ ] maintenance | 1 | vacuum-tables |
| - [ ] log | 10 | dir, keep-days, keep-problem-days, max-bytes, queue-size, batch-size, flush-millis |
| - [ ] storage | 6 | ttl-seconds, wait-millis, max-millis, max-entries, top-tables, low-free |
| - [ ] bundles | 2 | dir, stale-minutes |
| - [ ] merge | 32 | auto-merge, new-at-most, minhash-size, finding-near-at-least, finding-within-km |
| - [ ] limits | 17 | max-page, search, findings, snippet-chars, chunk-chars, reindex-chars |
| - [ ] ui | 40 | tiles, tiles-max-zoom, tiles-tone, base-map-source, marker-radius, viewport-debounce-ms, page-size |
| - [x] mcp | 2 | result-max-chars, arguments-max-chars |
| - [ ] query | 5 | user, password, timeout-ms, max-rows, max-cell-chars |
| - [ ] lint | 2 | max-items, suggestions |
| - [ ] media | 116 | user-agent, timeout-seconds, request-interval-ms, max-retries, per-collection keys |
| - [ ] events | 46 | timeout-seconds, min-year, max-year, region, merge-km, merge-years, per-catalogue keys |
| - [ ] acquire | 68 | contact-email, openalex/crossref/unpaywall/core URLs and keys, chain, allow-unauthorised, quotas |
| - [ ] auth | 8 | api-key, trusted-networks, authenticated-networks, refused-networks, proxy-networks |
| - [ ] cli | 15 | server-url, token-file, follow-timeout-seconds, plugins.install-dir, plugins.maven-repos |
| - [ ] places | 24 | point-tolerance-km, search-limit, children-limit, tree-limit, tree-depth, seed |
| - [ ] periods | 3 | periodo-url, periodo-collections, seed-file |
| - [ ] init | 3 | auto, data-dir, fetch-sources |
| - [ ] agents | 206 | enabled, auto-enrich, prompts-dir, providers.*, roles, chains, allowances, autopilot, scheduler, managers, approvals, watchdog |
| - [ ] runtime | 10 | enabled, home, data-dir, pg-port, converter-port, postgres.shared-buffers |
| - [ ] setup | 1 | completed |
| - [ ] config | 3 | watch, watch-debounce-ms, drain-seconds |
| - [ ] basemap | 53 | dir, bbox, setup-areas, min-free-gb, request-gap-ms, max-request-mb |

The live user config file and the LaunchAgent's environment (ADR 0006) are user data: `../migration.md` §2 carries them
unchanged, and an unknown key under `histmersion` is an error, never a warning (owner 2026-12-05, beyond B7);
`db.url` has no default (`../migration.md` §6).
