# CLI commands (59 top-level, 268 help pages)

Source: `modules/cli/src/test/resources/contract/cli-help.txt` (`CliHelpSnapshotSuite`), master `4bbd94b98`; the reference
page `docs/user-guide/reference/cli.md` is generated from the same help (`tools/gen-cli-docs.sh`).

Global options on every command: `--server <url>` and the provenance options `--by-plugin`, `--by-workflow`,
`--by-agent`, `--by-provider`, `--by-model` (ADR 0029). Every command answers `--json`, failures included (G112), and
exits with the code its problem's case decides: 0 ok, 1 usage, 2 refused, 3 unreachable, 4 not found, 5 conflict,
6 unavailable, 7 fault, 8 outcome unknown (ADR 0014). Following a job is bounded and survives one failed poll (G113).

The CLI is a pure HTTP client: no database driver, no credentials beyond the local token (AGENTS.md "Module
boundaries"). The exceptions today that run on the CLI's machine are `plugin …` (manages the local install, never the
database) and `calibre …`/`media covers`, which still read the local Calibre library in the CLI (#100, #135: planned to
move behind the server's collection or a client-side collection provider).

| command | subcommands |
|---|---|
| - [ ] `version` | |
| - [ ] `health` | |
| - [ ] `about` | |
| - [ ] `seed` | |
| - [ ] `reindex` | |
| - [ ] `search` | |
| - [ ] `facets` | |
| - [ ] `get` | |
| - [ ] `passages` | |
| - [ ] `geo-when` | |
| - [ ] `histogram` | |
| - [ ] `neighbors` | |
| - [ ] `graph` | |
| - [ ] `contradictions` | |
| - [ ] `put` | |
| - [ ] `patch` | |
| - [ ] `rename` | |
| - [ ] `delete` | |
| - [ ] `export` | |
| - [ ] `backup` | |
| - [ ] `backups` | |
| - [ ] `restore` | |
| - [ ] `maintenance` | `vacuum` |
| - [ ] `bundle` | `export` `verify` `import` `instance` |
| - [x] `merge` | `plan` `list` `show` `ledger` — M8 S7; also `session`, `session put`, `resolutions` |
| - [ ] `merge` | `apply` |
| - [ ] `article` | `list` `get` `put` `patch` `lint` `check` `coverage` `review` `delete` `export` `import` `versions` `version` `rename` |
| - [ ] `places` | `search` `show` `children` `site-types` `rename` `name` (`add` `rm` `list`) `set` `overrides` `merge` `rm` `add` `import` `seed` `fetch` `sources` `load` `rebuild` `build-hierarchy` |
| - [ ] `periods` | `search` `show` `seed` `import` `fetch` |
| - [ ] `init` | |
| - [ ] `events` | `search` `show` `patch` `rename` `import` `rederive` `corrections` `catalogues` `links` `candidates` `leads` |
| - [ ] `attestations` | `search` `show` `add` `rm` |
| - [ ] `candidates` | `sweep` `mark` |
| - [ ] `goals` | `list` `get` `update` `plan` `link` `unlink` `schedule` `schedules` `rename` |
| - [ ] `agent-state` | `list` `get` `set` |
| - [ ] `agent` | `models` (`set` `reset`) `allowance` `quota` (`hold` `release` `floors` `fallthrough` `refresh`) `generate` `doctor` `probe` `run` `runs` `show` `compare` `pause` `resume` `cancel` `approvals` `approve` `reject` `digest` `decide-all` `managers` `manager` (`new` `status` `items` `events` `pause` `resume` `stop` `hint` `enqueue` `hold` `release` `skip` `reopen` `priority` `cron` `config`) `enqueue` `autopilot` (`status` `on` `off` `drain` `undrain` `repair-acquire` `focus` `mode`) `scheduler` (`status` `queue` `why` `strategy`) `stalls` |
| - [ ] `media` | `import` `providers` `covers` `list` `show` `fill-licences` `detail` `patch` |
| - [ ] `asset-links` | `search` `add` `rm` |
| - [ ] `lint` | |
| - [ ] `queue` | `acquire` (`add` `recheck` `why`) `tasks` (`add`) `log` (`add`) `done` `edit` `patch` `rm` `export` `import` |
| - [ ] `query` | |
| - [ ] `schema` | |
| - [ ] `discover` | `search` `meta` `wikirefs` |
| - [ ] `refs` | |
| - [ ] `assess` | `update-retractions` |
| - [ ] `followups` | |
| - [ ] `ingest` | |
| - [ ] `archive` | `search` `info` `import` |
| - [ ] `calibre` | `search` `import` `link` `push` `update` `set` `audit` `sync` `gaps` |
| - [ ] `reocr` | |
| - [ ] `assets` | |
| - [ ] `jobs` | `pause` `resume` `cancel` |
| - [ ] `activity` | |
| - [ ] `log` | |
| - [ ] `state` | |
| - [ ] `bookmarks` | `list` `add` `rm` |
| - [ ] `notes` | `list` `show` `add` `edit` `rm` |
| - [ ] `config` | `path` `reload` `get` `set` `unset` `restart` |
| - [ ] `basemap` | `status` `fetch` `rm` |
| - [ ] `plugin` | `add` `rm` `list` `status` `rebuild` `rollback` `new` `repo` `api-jar` |

## Other binaries and entry points

From AGENTS.md ("No free-standing helper objects", entry points) and `scripts/bundle/`:

- [ ] `histmersion-server` (`server.histmersionServer`), with `--self-check` (time zones, resources)
- [ ] `histmersion` (`cli.histmersionCli`)
- [ ] the web page's entry (`web.histmersionWeb`)
- [ ] the relink kit's tool (`server.plugins.pluginTool`) and `bin/histmersion-relink`
- [ ] `bin/histmersion-server-jvm` (JVM mode with user plugins)
- [ ] `libexec/histmersion-server-verified` (GPG provenance check, ADR 0003)
- [ ] `histmersion-signing` (`setup-macos`, `use-gpg`), `histmersion-toolchain install`
- [ ] the agent-definitions generator (`server.agents.generatePlugin`, `just plugin`)
- [ ] the plugin dependency resolver (`pluginresolver.pluginResolver`)
