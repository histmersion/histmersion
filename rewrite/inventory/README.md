# Inventory: what the new app must do on day one

Every list in this directory is a checklist the new application must reach before the cut-over (`../roadmap.md`,
milestone M12). Each list names the file it was derived from, at master `4bbd94b98`, and how to derive it again. A
derived list is regenerated, never edited by hand, when the current app changes before the cut-over; a hand-written
list (web views, background work) says so.

| file | what | derived from | mechanically? |
|---|---|---|---|
| [rest-endpoints.md](rest-endpoints.md) | 237 paths, 283 operations | `modules/server/src/test/resources/contract/openapi.json` | yes (`jq`) |
| [mcp-tools.md](mcp-tools.md) | 83 MCP tools, 10 agent tools, 15 agent roles | `contract/mcp-tools.json`, `contract/toolbox.json`, `oracle/automation/workflows.txt` | yes |
| [cli.md](cli.md) | 59 top-level commands, 268 help pages | `modules/cli/src/test/resources/contract/cli-help.txt` | yes |
| [web.md](web.md) | routes, windows, sections, server pages, map features | `modules/web/src/main/scala/com/histmersion/web/{Route,WindowKey,*Section,ActivityTab}.scala`, `docs/user-guide/exploring/web-ui.md` | enums yes; features by hand |
| [plugins.md](plugins.md) | 33 plugins, SPI v4 surface, plugin tooling | `contract/plugins.json`, `modules/plugin-api/plugin-api-api.txt`, `plugin-platform.txt` | yes |
| [background.md](background.md) | 17 job kinds, 9 workflows, 4 manager kinds, loops and threads | `oracle/job-kinds.txt`, `oracle/automation/workflows.txt`, `oracle/registries/engine.txt`, thread names in server main | lists yes; loops by hand |
| [database.md](database.md) | 92 tables, jsonb shapes, 30 functions, 70 triggers, migrations V109–V116 | `modules/db/src/main/resources/db/migration/V1*.sql` | yes (`grep`) |
| [config.md](config.md) | 28 settings sections, 703 keys | `contract/settings.json` | yes |
| [packaging.md](packaging.md) | native binaries, bundle, relink kit, installers, signing, converter, docs site, CI | `scripts/bundle/`, `justfile`, `.github/workflows/`, `docs/user-guide/` | by hand |
| [planned.md](planned.md) | planned functionality from open issues, the register and the design reviews | `gh issue list --state open`, issues #49 #61 #62 #132 | by hand, issue numbers cited |

## How each list is derived again

Run from a checkout of the current app (paths relative to its root; `C=modules/server/src/test/resources/contract`):

```bash
# REST: one line per path with its methods
jq -r '.paths | to_entries[] | "\(.key) \(.value|keys|map(ascii_upcase)|join(" "))"' $C/openapi.json
# MCP tools with the first line of each description
jq -r '.result.tools[] | "\(.name) — \(.description|split("\n")[0])"' $C/mcp-tools.json
# CLI: every help page title
grep -E '^==== ' modules/cli/src/test/resources/contract/cli-help.txt
# plugins and what each provides
jq -r '.plugins[] | "\(.id) [\(.provides|join(","))]"' $C/plugins.json
# settings: keys per section
jq -r '.sections[] | "\(.id): " + ([.. | objects | select(has("key")) | .key] | length | tostring)' $C/settings.json
# tables
grep -hoE 'CREATE TABLE (public\.)?[a-z_]+' modules/db/src/main/resources/db/migration/V1*.sql | sort -u
```

## What "reached" means

An item is ticked when the new app's acceptance proof for it passes (`../roadmap.md` names the proof per milestone):
the same contract snapshot line, the same oracle output, or the read-equivalence harness (`../migration.md` §4)
agreeing on a restored copy of the live database. A deliberate change of behaviour is not a tick: it is listed in
`../migration.md` §6 (intended differences) with the owner's decision, and the inventory line points there.
