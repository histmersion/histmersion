# Contributing to Histmersion

The rules every contributor, human or agent, follows. Each rule is a short skill in `docs/contributing/<name>/SKILL.md`,
so an agent loads only the ones its task needs. The design they implement is `rewrite/` on `next`. The mechanism that
fails the build for each rule is in `rewrite/enforcement.md`.

## Agents

Each skill lives once, in `docs/contributing/<name>`, and the harnesses' skill folders hold symlinks to it:

- **Claude Code** reads `.claude/skills/<name>`.
- **Codex** and other harnesses following the `.agents` convention read `.agents/skills/<name>`.
- **A harness that reads another folder** gets the same symlinks added there, in the PR that adopts it.
- **A harness without skills** gets the names of the relevant skills in its brief.

A new skill gets its links in every folder above, in the same PR.

Hooks guard some rules in Claude Code only. Every other harness follows them by hand.

## Working

| skill | use when |
|---|---|
| [`asking-the-owner`](docs/contributing/asking-the-owner/SKILL.md) | blocked, about to wait, or needing a decision |
| [`plans-and-deferrals`](docs/contributing/plans-and-deferrals/SKILL.md) | planning, a new request, tempted to defer |
| [`agents-and-harnesses`](docs/contributing/agents-and-harnesses/SKILL.md) | spawning agents, running Codex, Vibe and others |
| [`reporting`](docs/contributing/reporting/SKILL.md) | reporting results, writing PR descriptions |
| [`issues-and-documents`](docs/contributing/issues-and-documents/SKILL.md) | recording a task, decision or shortcut; adding a document |

## Git and publishing

| skill | use when |
|---|---|
| [`branches-and-landing`](docs/contributing/branches-and-landing/SKILL.md) | opening, stacking or merging a PR |
| [`commits`](docs/contributing/commits/SKILL.md) | committing, rewriting your branch, setting work aside |
| [`worktrees`](docs/contributing/worktrees/SKILL.md) | creating or removing a worktree |
| [`push-gates`](docs/contributing/push-gates/SKILL.md) | before every push |
| [`public-content`](docs/contributing/public-content/SKILL.md) | writing anything that gets published |

## Commands and the machine

| skill | use when |
|---|---|
| [`editing-files`](docs/contributing/editing-files/SKILL.md) | changing files, above all many at once |
| [`running-sbt`](docs/contributing/running-sbt/SKILL.md) | compiling, testing, looking up symbols |
| [`waiting-on-builds`](docs/contributing/waiting-on-builds/SKILL.md) | running and waiting on long commands |
| [`shared-machine`](docs/contributing/shared-machine/SKILL.md) | heavy jobs, test databases, processes, refusals |

## Enforcement

| skill | use when |
|---|---|
| [`no-suppressions`](docs/contributing/no-suppressions/SKILL.md) | a rule fails and you want it quiet |
| [`changing-rules`](docs/contributing/changing-rules/SKILL.md) | changing enforcement, canaries, architecture tests |
| [`macro-output`](docs/contributing/macro-output/SKILL.md) | a rule fires on macro or inline output |
| [`libraries`](docs/contributing/libraries/SKILL.md) | adding or choosing a dependency |

## Code

| skill | use when |
|---|---|
| [`newtypes`](docs/contributing/newtypes/SKILL.md) | a primitive in a signature; `.value`; building a newtype |
| [`parse-dont-validate`](docs/contributing/parse-dont-validate/SKILL.md) | invariants, checking input, reading stored data |
| [`vocabularies`](docs/contributing/vocabularies/SKILL.md) | closed sets, Booleans |
| [`models-per-layer`](docs/contributing/models-per-layer/SKILL.md) | records crossing wire, domain and stored layers |
| [`module-boundaries`](docs/contributing/module-boundaries/SKILL.md) | dependencies between projects; CLI, web, plugin code |
| [`packages-and-imports`](docs/contributing/packages-and-imports/SKILL.md) | package clauses, imports, references |
| [`package-by-feature`](docs/contributing/package-by-feature/SKILL.md) | where a type goes; its visibility |
| [`naming`](docs/contributing/naming/SKILL.md) | naming types, members, ids |
| [`functions-on-types`](docs/contributing/functions-on-types/SKILL.md) | functions, objects, file layout, entry points |
| [`services`](docs/contributing/services/SKILL.md) | services, in-memory twins, contract suites |
| [`operations`](docs/contributing/operations/SKILL.md) | endpoints, MCP tools, CLI commands, controllers |
| [`access-control`](docs/contributing/access-control/SKILL.md) | authentication, permissions, sessions, request handling |
| [`transactions`](docs/contributing/transactions/SKILL.md) | repositories, transactions |
| [`sql`](docs/contributing/sql/SKILL.md) | SQL, Magnum queries |
| [`stored-data`](docs/contributing/stored-data/SKILL.md) | migrations, tables, stored JSON, lifecycle columns |
| [`problems`](docs/contributing/problems/SKILL.md) | failures, exceptions, statuses and exit codes |
| [`derivation`](docs/contributing/derivation/SKILL.md) | codecs, schemas, config readers, CanEqual, DbCodec |
| [`configuration`](docs/contributing/configuration/SKILL.md) | settings, constants, reading config |
| [`globals-and-io`](docs/contributing/globals-and-io/SKILL.md) | time, environment, locale, files, processes, HTTP, output |
| [`data-and-loops`](docs/contributing/data-and-loops/SKILL.md) | updating records, folds, arguments, casts, non-empty |
| [`concurrency-and-resources`](docs/contributing/concurrency-and-resources/SKILL.md) | forks, resources, shared state, capture checking |
| [`secrets-and-grants`](docs/contributing/secrets-and-grants/SKILL.md) | keys, credentials, the SQL hatch, tool grants |
| [`plugins`](docs/contributing/plugins/SKILL.md) | plugins, plugin-api, plugin-host, the testkit |
| [`web-styling`](docs/contributing/web-styling/SKILL.md) | CSS, classes, colours, controls |
| [`web-page`](docs/contributing/web-page/SKILL.md) | page requests, state, markup, performance |
| [`surfaces`](docs/contributing/surfaces/SKILL.md) | what the CLI, MCP or REST accept and return |
| [`testing`](docs/contributing/testing/SKILL.md) | writing or running tests; re-recording snapshots |
| [`comments`](docs/contributing/comments/SKILL.md) | about to write a comment or Scaladoc |
| [`native-image`](docs/contributing/native-image/SKILL.md) | dependencies; native-image failures |
| [`verified-code`](docs/contributing/verified-code/SKILL.md) | Stainless-verified parts |
| [`time-and-places`](docs/contributing/time-and-places/SKILL.md) | years, periods, deep time, time views |

## Changing these rules

A rule here records the owner's decision. Change one only with the owner's agreement, in the same PR as the check that
enforces it, and keep each skill short and about one thing.
