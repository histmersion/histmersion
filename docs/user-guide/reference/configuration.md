# Configuration

!!! note "Generated tables"
    The settings table between the configuration reference markers is generated from the server's
    settings (`just reference-docs`; `ReferencePagesSuite` fails when it is stale). Next requires an explicit `histmersion.db.url`; it has no default. Read the running
    server's `config get` for effective values and the settings file for explicit choices.

`histmersion.agents.trace.keep-messages-days` (30, `HISTMERSION_AGENTS_KEEP_MESSAGES_DAYS`) deletes older trace
messages at reconciliation and after runs. A nonpositive value keeps all messages. Pruning runs at most once per
`histmersion.agents.trace.prune-every-minutes` (60, with a minimum effective interval of one minute).
Both settings apply after reload. Attempts, checkpoint outputs, errors and spending remain stored.

Approval controls under `histmersion.agents.approvals` are live: `list-limit` (50), `list-most` (500) and
`note-limit` (2000 characters) are positive integers. Their overrides are
`HISTMERSION_AGENTS_APPROVALS_LIST_LIMIT`, `HISTMERSION_AGENTS_APPROVALS_LIST_MOST` and
`HISTMERSION_AGENTS_APPROVALS_NOTE_LIMIT`. `auto-wait` is a nonnegative number of seconds
(`HISTMERSION_AGENTS_APPROVALS_AUTO_WAIT`); zero, the default, supplies no deadline. A configured automatic kind derives its
decide-by instant from proposal creation plus that duration. Manual kinds have no deadline. Changing the setting
recalculates the projection without deciding anything. An admitted person's run may decide configured automatic
kinds using only its recorded starter's current research and owner permissions. Missing permission leaves an open
proposal. Unattended execution remains disabled until configured system-role authority is available.

With the bundled runtime on, the server starts the bundled PostgreSQL only while `histmersion.db.url` is a loopback
URL on `histmersion.runtime.pg-port` (the URL the installer writes): it initialises `<data>/pg` on the first start,
adopts its cluster if it is already running, creates the configured database, and stops the cluster when the server
stops (fast, then immediately after `histmersion.runtime.postgres.stop-seconds`). It refuses to start when the data
directory belongs to another PostgreSQL major version, is not a cluster, or when another server answers on the port.
Any other URL is an external database the server does not start or stop.

On `next`, `histmersion.acquire.candidates.stored-authors` (8) and
`histmersion.acquire.candidates.abstract-chars` (2000) bound the authors and abstract characters
retained for each newly discovered candidate. Override them with
`HISTMERSION_ACQUIRE_CANDIDATES_STORED_AUTHORS` and
`HISTMERSION_ACQUIRE_CANDIDATES_ABSTRACT_CHARS`. Changes apply to subsequent sweeps after
configuration reload; they do not rewrite stored candidates.

Event lists and research leads use `histmersion.limits.search` as their default page size.
Correction lists use `histmersion.events.corrections-limit` (50 by default), overridden by
`HISTMERSION_EVENTS_CORRECTIONS_LIMIT`. All three respect `histmersion.limits.max-page`.
These settings apply after configuration reload; `histmersion.personal.list-limit` controls
personal lists independently.
MCP event pages include continuation hints and offer a full-set request up to
`histmersion.events.full-set-max` (500 by default, `HISTMERSION_EVENTS_FULL_SET_MAX`).
This hint setting also applies after reload.

On the `next` server, `histmersion.data.credits` is the ordered list returned by
`histmersion data credits`, `GET /api/data/credits` and MCP `data_credits`. Each entry has
`name`, `used-for`, `licence`, nullable `licence-url`, `credit`, `url` and Boolean `on-map`.
The bundled list retains the original seventeen dataset credits. `HISTMERSION_DATA_CREDITS`
can replace the list with a HOCON or JSON array of records. Changes apply when the server
restarts.

The `next` server's `data storage` report uses the configured basemap directory and the
existing `histmersion.storage.max-entries` and `histmersion.storage.max-millis` limits.
Changes to these limits apply to the next report after configuration reload.
The report walks metadata on request, preserving an
absent directory; it does not read file contents. About's background storage cache and
database-table statistics remain separate from this report.

!!! tip "In short"
    Put the settings you change in `~/.config/histmersion/histmersion.conf`, under `histmersion { … }`,
    and run `histmersion config reload`. `histmersion config path` says where the file is;
    `histmersion about` says which file the running server read. An environment variable of the
    service wins over the file.

Everything runtime-tunable is in
[`modules/config/src/main/resources/reference.conf`](https://github.com/histmersion/histmersion/blob/master/modules/config/src/main/resources/reference.conf).
Nothing is hardcoded anywhere else — a test greps `src/main` for literal ports and fails the build if
one reappears. Most keys take an env override (the table below).

**The config file.** Settings you change go in `histmersion.conf`, with the same keys as
`reference.conf` under `histmersion { … }` — only the ones you change:

```hocon
histmersion {
  converter.parallelism = 2
  agents.step.max-tokens = 8192
}
```

It is `$HISTMERSION_CONFIG` when that is set, else `$XDG_CONFIG_HOME/histmersion/histmersion.conf`
(default `~/.config/histmersion/histmersion.conf`) on macOS and Linux alike — with your other
settings, not in the server-owned data directory, which never moves it.

Precedence, highest first: **environment variable > `histmersion.conf` > `reference.conf`**. An env var
beats the file even for a key the file sets — so a setting in the LaunchAgent's `EnvironmentVariables`
(or the Linux service's `Environment=`) wins over the file; remove it there to manage the setting in the
file. Only the environment can move the file (nothing inside it does). The file is read at startup
and again on `histmersion config reload` (below): no restart after editing. A missing file is fine; a
file that does not parse, or a value of the wrong type, stops the server (exit 3) with the file and the
key in the log (and makes a reload change nothing). So does a key under `histmersion { … }` that is no
setting (a typo such as `agents.step.max-token`, or a block named `database` instead of `db`): the log names
it, and the server does not start until it is corrected, so a typo never leaves a setting at its default
unnoticed. The same holds for a plugin's block: a key its plugin does not know leaves that plugin off, failed,
with the key named. The settings a plugin declares (its own defaults, `plugins.<id>.*`) are not in the tables
below: `GET /api/settings` and the web page's Plugins section list every found plugin's, user plugins included,
read from the plugins the server holds at the moment. A key outside `histmersion { … }` is logged as a warning and ignored. There is no
default database: the server does not start until `db.url` is set (in the file or `HISTMERSION_DB_URL`).
`histmersion about` (and the web UI's About window) says which file the running server read and lists ignored keys;
`histmersion config path` prints the location on this machine and checks the file. The CLI reads the
same file (`cli.server-url`, `cli.calibre.*`). The installers write a commented template, with no
settings, when there is no file, and never touch an existing one.

## Reloading the config (no restart)

`histmersion config reload` (REST `POST /api/config/reload`, the MCP `config` tool with
`action: "reload"`) makes the running server read its config file again and switch to it in place —
the database included. The server's components form a graph (pool → migrations → read-only pool,
agent lease; plugins → acquisition clients; the file watcher): a reload rebuilds the ones whose keys
changed and everything that depends on them, **beside** the running ones, and switches over only when
all of them built. So a reload that names a database that is not there, a file that does not parse or a
mistyped value changes **nothing**, and says why.

- **The database.** A changed `db.*` opens a pool on the new database, migrates it, provisions the
  read-only role there, claims the agent lease there (giving it up on the old one) and fails the new
  database's interrupted jobs, as a start does. Work that started before the switch — a request, an OCR
  job, an agent run, a background job — finishes on the database it started on; new work goes to the new
  one. The old pool closes when its last user lets go; the reload waits `config.drain-seconds` for that
  and then reports what is still draining (it keeps draining; nothing is cut off).
- **Plugins.** Only the plugins whose `plugins.<id>` block changed are registered again — all of them
  when `plugins.order` or a secret vault's block changed, and all but the built-in media collections and
  event catalogues when `acquire.*` changed (those read their `media.*`/`events.*` settings at each
  import, so a change there rebuilds no plugin). A plugin whose settings hold a
  secret is registered again on every reload, so a rotated password needs only a reload.
- **Everything else** — limits, the agents' and managers' settings, media allowlists, the acquisition
  chain and TLS roots, quotas, the API key, the converter's URL — is read per request or per unit of
  work, and applies at once.
- **Restart-only**, kept at the running value and listed in the report: `server.host`, `server.port`,
  `server.request-timeout-seconds` and `server.shutdown-grace-seconds` (the listener is bound once — a second listener would buy little for
  a setting the LaunchAgent and `.mcp.json` also name), `runtime.*` (the bundled Postgres and converter
  are started once), `agents.enabled`, `agents.max-concurrent-runs`, `agents.max-llm-calls-in-flight` and
  `converter.parallelism` (pool sizes), and who is let in — `auth.trusted-networks`,
  `auth.authenticated-networks`, `auth.refused-networks`, `auth.proxy-networks`, `auth.trusted-as`, `auth.hosts`,
  `auth.origins` (checked against the bind addresses once, when the listener is bound), and `auth.api-key` and
  `auth.session-hours` (read once at start; a new key ends every browser session).
- **The environment** is the one read at startup: a reload re-reads the file only.

The report lists the settings applied, the restart-only ones not applied, the components rebuilt, the
plugins registered again, what is still draining, and any error; the CLI exits 2 when nothing was
applied because of an error. With `config.watch = true` the server reloads by itself
`config.watch-debounce-ms` after the file last changed (off by default; on macOS the JDK's file watcher
polls, so a change can take a few seconds to be seen).

## Changing settings from Settings or the command line

Settings in the web UI, the first-run setup, `histmersion config get|set|unset` and the MCP `config` tool
(`action: get|set|unset`) read and change **this same file** — never the database — so it stays the one
place settings live and can be repaired with a text editor when the server, the database or the web UI is
not running. `GET /api/settings[?prefix=acquire]` lists every setting (what the file says, what applies and
where it comes from — default, file or environment — its default, the comment that documents it in
`reference.conf`, its environment variable, whether it is restart-only); `POST /api/settings` changes some:

```json
{"changes": [{"key": "backups.keep", "value": "10"}, {"key": "ui.page-size"}], "version": "<from GET>"}
```

(a change without `value` takes the setting out of the file, back to its default). A change is made to the
file's **text** (sconfig's `ConfigDocument`), so its comments, order, layout, includes and unknown keys stay
as they are; written to a temporary file beside it; read back with its includes (the change must be what
the file now says); loaded as the server loads it; and only then moved over the file in one step, the old
text kept as `histmersion.conf.bak` (the file's permissions too). Refused, with the reason and the file
untouched:

- a value of the wrong kind, a key that is no setting (with the closest ones), or one the server could not
  start with;
- a setting the file writes with a substitution (`${…}`) or `+=`, or one set in an included file — kept
  exactly as written: change it there;
- a credential's value: a plugin's credential is written as a **reference** (`env:<NAME>`, `<vault>:<entry>`),
  `value:<literal>` only with `literalConsent: true` (a warning says anyone who can read the file can read it);
  a setting that holds the credential itself (`auth.api-key`, `db.password`, the AI providers' `api-key`) is
  never written — set its environment variable. No answer ever carries a credential's value: only whether it
  is set and how it is referred to;
- a change made against a `version` the file no longer has (it changed in an editor or another window): 409.

After a change the server reloads (above); a restart-only setting is listed with **Restart the server now**
where the server runs under its LaunchAgent or systemd unit (`POST /api/server/restart`, `histmersion config
restart`: the server exits with `server.restart-exit-code` and its service starts it again). `histmersion
config get|set|unset` change the file on this machine directly with `--local`, or when the server does not
answer. Setting a value the file already holds writes nothing.

The **first-run setup** is offered while `setup.completed` is false and the file sets nothing of its own;
finishing or skipping it writes `setup.completed = true`.

## Blocking more hosts

The landing-page step of the acquisition chain (`oa-landing`) never reads a page from a host in
`acquire.landing.deny-hosts`, nor a PDF such a page names: the shipped list names publishers and
sites that are not repositories.
To block further sites, list them in `deny-hosts-extra`, which is **added** to that list. Setting
`deny-hosts` itself replaces the whole list, so the shipped publishers would no longer be denied:

```hocon
histmersion {
  # hosts this install must never fetch from (each entry also matches its subdomains)
  acquire.landing.deny-hosts-extra = "blocked.example,another.example"
}
```

Then run `histmersion config reload`. The same value can come from
`HISTMERSION_ACQUIRE_LANDING_DENY_HOSTS_EXTRA`.

## Open-access publishers

A publisher's page is never read — except an open-access location on a host in
`acquire.landing.oa-publisher-hosts`: publishers whose robots.txt and terms permit a script to
download their open-access PDFs. Such a page is read only when an index (OpenAlex, Unpaywall) calls
the location open access, and gives only PDFs on those hosts: its `citation_pdf_url` and, on an Open
Journal Systems site, its PDF galley. A location named only by its `doi.org` link is looked up in the
DOI handle API (`acquire.doi-handles.url`) and read when it resolves to one of these hosts.

The shipped list (checked on 2026-10-23) is `ejournals.eu` and Open Research Europe (`ore.eu`,
`open-research-europe.ec.europa.eu`), and since 2026-12-04 the National Library of Sweden's journal
platform `publicera.kb.se` (its robots.txt keeps scripts out of `/cache/` only). Stockholm University Press, MDPI, Brill and De Gruyter Brill
refuse scripts or reserve text and data mining, doiserbia's robots.txt admits only search engines,
and OpenEdition's PDFs are for subscribing libraries — so they are left out. When one of their
open-access works has no other copy, `histmersion ingest` puts it on the acquisition list as a
download in the browser (topic `browser download`); download it there and bring it in with
`histmersion ingest <file> --citekey <citekey>`. Add a host to the list only after checking its
robots.txt and terms the same way.

The publishers that refuse scripts are listed in `acquire.landing.browser-download-hosts` (De Gruyter
and De Gruyter Brill, MDPI, Stockholm University Press, Brill, doiserbia). Nothing is fetched from them
in any other way. When no copy of a **gold** (or diamond) open-access work was found and one of its
open-access locations is on one of these hosts, every ingest — yours, and a watcher's legal-only
ingest — adds one acquisition item, unless an item already names the DOI: the citation, the DOI, the
licence the index gives, the page to download it from, and the `histmersion ingest` command with the
citekey to use.

## Every setting

The settings of backups and portable bundles are listed with them, in
[Backups, exports and moving a collection](../how-to/backup-and-bundles.md).

The table below is generated from the production settings catalogue, including environment overrides,
reload behavior and credential disclosure rules. Regenerate it with `bash tools/gen-reference-docs.sh`;
`--check` rejects stale pages. Open blocks accept dynamic keys, so their prefixes are listed separately.
`Rebuilt` settings take effect through configuration reload; `SetOnce` settings require a restart,
with the reason shown in parentheses. Credential defaults are withheld by the catalogue's disclosure policy.

<!-- BEGIN CONFIGURATION REFERENCE (generated by tools/gen-reference-docs.sh — do not edit by hand) -->

| key | kind | environment | default | change | description |
| --- | --- | --- | --- | --- | --- |
| <code>histmersion.acquire.agents-may-use-unauthorised</code> | Flag | <code>HISTMERSION&#95;ACQUIRE&#95;AGENTS&#95;MAY&#95;USE&#95;UNAUTHORISED</code> | <code>false</code> | Rebuilt | An agent's ingest (the MCP &#96;ingest&#95;doi&#96; tool) is legal-only. With this true, and allow-unauthorised true too, an agent that asks for it (&#96;legalOnly: false&#96;) may also ask the unauthorised fetchers. Only a person changes it: the MCP &#96;config&#96; tool refuses to. |
| <code>histmersion.acquire.allow-unauthorised</code> | Flag | <code>HISTMERSION&#95;ACQUIRE&#95;ALLOW&#95;UNAUTHORISED</code> | <code>false</code> | Rebuilt | A fetcher that declares Access.Unauthorised (none ships with Histmersion) runs only when this is true, after the others, logged at WARN — and never on the legal path (a watcher's auto-ingest, the acquisition list's re-check, an ingest without &#96;--allow-unauthorised&#96;, an archive.org import), whatever this says. An ingest is legal-only unless the person asks otherwise for that one ingest. Only a person changes it: the MCP &#96;config&#96; tool refuses to. |
| <code>histmersion.acquire.archive-org.url</code> | Text |  | <code>"https://archive.org"</code> | Rebuilt |  |
| <code>histmersion.acquire.arxiv.url</code> | Text |  | <code>"https://arxiv.org"</code> | Rebuilt |  |
| <code>histmersion.acquire.candidates.abstract-chars</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CANDIDATES&#95;ABSTRACT&#95;CHARS</code> | <code>2000</code> | Rebuilt | maximum abstract characters retained per discovered candidate |
| <code>histmersion.acquire.candidates.arxiv-api-url</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;ARXIV&#95;API&#95;URL</code> | <code>"https://export.arxiv.org/api/query"</code> | Rebuilt |  |
| <code>histmersion.acquire.candidates.authors-per-source</code> | Number |  | <code>2</code> | Rebuilt | the first and the last author of each |
| <code>histmersion.acquire.candidates.indexes</code> | Items |  | <code>&#91;"openalex","crossref","europepmc","arxiv","core"&#93;</code> | Rebuilt | core only with acquire.core.key |
| <code>histmersion.acquire.candidates.lookback-days</code> | Number |  | <code>365</code> | Rebuilt | a watch read for the first time reads this far back |
| <code>histmersion.acquire.candidates.per-watch</code> | Number |  | <code>25</code> | Rebuilt | results read per watch and sweep |
| <code>histmersion.acquire.candidates.sources</code> | Number |  | <code>12</code> | Rebuilt | the goal's sources whose citing works and authors are watched |
| <code>histmersion.acquire.candidates.stored-authors</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CANDIDATES&#95;STORED&#95;AUTHORS</code> | <code>8</code> | Rebuilt | maximum authors retained per discovered candidate |
| <code>histmersion.acquire.chain</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;CHAIN</code> | <code>"archive-org,unpaywall,core,openalex,pmc,arxiv,landing,pmc-text"</code> | Rebuilt | The acquisition CHAIN: the source fetchers the plugins registered, asked in this order until one has a copy. Comma-separated fetcher ids; a fetcher not listed runs after these, in plugin order, and an id no enabled plugin registered is skipped. The built-in plugins register: archive-org (archive-org), the open-access indexes — oa-unpaywall (unpaywall), oa-core (core), oa-openalex (openalex), oa-landing (landing) — pmc (pmc, pmc-text) and arxiv (arxiv); switch one off with histmersion.plugins.&lt;id&gt;.enabled = false. |
| <code>histmersion.acquire.contact-email</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;CONTACT&#95;EMAIL</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.acquire.core.api-downloads</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;API&#95;DOWNLOADS</code> | <code>2</code> | Rebuilt | outputs of one work fetched through /outputs/&lt;id&gt;/download when downloadUrl fails; each charged the drop of X-RateLimit-Remaining it caused, else lookup-cost |
| <code>histmersion.acquire.core.api-key</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;API&#95;KEY</code> | credential: FromEnvironment | Rebuilt |  |
| <code>histmersion.acquire.core.daily-tokens</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;DAILY&#95;TOKENS</code> | <code>900</code> | Rebuilt | tokens a day, both uses together (CORE allows 1,000) |
| <code>histmersion.acquire.core.exhausted-pause-seconds</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;EXHAUSTED&#95;PAUSE&#95;SECONDS</code> | <code>60</code> | Rebuilt | a 429 or Remaining 0 without a retry time: pause this long |
| <code>histmersion.acquire.core.lookup-cost</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;LOOKUP&#95;COST</code> | <code>1</code> | Rebuilt | tokens one DOI lookup (search/works, limit 1) costs |
| <code>histmersion.acquire.core.max-wait-seconds</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;MAX&#95;WAIT&#95;SECONDS</code> | <code>30</code> | Rebuilt | a call waits this long for its slot under per-minute, else is not made |
| <code>histmersion.acquire.core.per-minute</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;PER&#95;MINUTE</code> | <code>20</code> | Rebuilt | calls in any 60 s (CORE allows a personal key 25) |
| <code>histmersion.acquire.core.search-cost</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;SEARCH&#95;COST</code> | <code>1</code> | Rebuilt | tokens one saved-query search costs |
| <code>histmersion.acquire.core.search-daily-tokens</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;SEARCH&#95;DAILY&#95;TOKENS</code> | <code>600</code> | Rebuilt | of those, what searches may spend: the rest is kept for PDF lookups |
| <code>histmersion.acquire.core.url</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;CORE&#95;URL</code> | <code>"https://api.core.ac.uk/v3"</code> | Rebuilt |  |
| <code>histmersion.acquire.crossref.url</code> | Text |  | <code>"https://api.crossref.org"</code> | Rebuilt |  |
| <code>histmersion.acquire.datacite.url</code> | Text |  | <code>"https://api.datacite.org"</code> | Rebuilt | DataCite's REST API: &#96;/dois/&lt;doi&gt;&#96; gives where a DataCite DOI resolves (a repository's item page for most humanities theses, reports and chapters; Crossref does not know these DOIs) |
| <code>histmersion.acquire.defaults.archive-rows</code> | Number |  | <code>8</code> | Rebuilt | archive.org search rows |
| <code>histmersion.acquire.defaults.followups-limit</code> | Number |  | <code>100</code> | Rebuilt | followups: max citing papers fetched |
| <code>histmersion.acquire.defaults.low-cited-at</code> | Number |  | <code>3</code> | Rebuilt | &lt; this many citations, and old, -&gt; "low-impact" |
| <code>histmersion.acquire.defaults.min-year</code> | Number |  | <code>1900</code> | Rebuilt | discover: oldest publication year considered |
| <code>histmersion.acquire.defaults.search-limit</code> | Number |  | <code>25</code> | Rebuilt | discover search page size |
| <code>histmersion.acquire.defaults.stale-before</code> | Number |  | <code>2018</code> | Rebuilt | the year "old" starts before |
| <code>histmersion.acquire.defaults.title-match-at</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;TITLE&#95;MATCH&#95;AT</code> | <code>0.6</code> | Rebuilt | an import closes the open acquisition items that name its DOI; one whose text resembles its title and first author this much (0..1) is only listed as a possible match, never closed |
| <code>histmersion.acquire.defaults.well-cited-at</code> | Number |  | <code>50</code> | Rebuilt | &gt;= this many citations -&gt; "current" |
| <code>histmersion.acquire.doi-handles.url</code> | Text |  | <code>"https://doi.org/api/handles"</code> | Rebuilt | The DOI handle API (#2550): &#96;/&lt;doi&gt;?type=URL&#96; gives where any DOI resolves, without following it. Asked only for an open location on an open-access publisher (landing.oa-publisher-hosts) that an index names by its doi.org link alone |
| <code>histmersion.acquire.download.max-bytes</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;DOWNLOAD&#95;MAX&#95;BYTES</code> | <code>209715200</code> | Rebuilt | the largest such copy, in bytes; a larger one is no copy. Only https URLs on public addresses are read, each redirect alike |
| <code>histmersion.acquire.europepmc.url</code> | Text |  | <code>"https://www.ebi.ac.uk/europepmc/webservices/rest"</code> | Rebuilt | Europe PMC's REST API (#1523): a DOI search names the work's PMCID and the full-text links it knows; keyless, no e-mail parameter, asked with &#96;public-user-agent&#96; |
| <code>histmersion.acquire.landing.academic-host-words</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;ACADEMIC&#95;HOST&#95;WORDS</code> | <code>"repository,repositorio,repositori,depot,eprints,dspace,pure,research-portal,researchprofiles,publikationen,opus,edoc,digibug,uni-,univ"</code> | Rebuilt |  |
| <code>histmersion.acquire.landing.allow-hosts</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;ALLOW&#95;HOSTS</code> | <code>"zenodo.org,figshare.com,osf.io,hal.science,hal.archives-ouvertes.fr,core.ac.uk,depot.ceon.pl,researchprofiles.ku.dk,pure.mpg.de,edoc.hu-berlin.de,repository.cam.ac.uk,ora.ox.ac.uk,discovery.ucl.ac.uk,eprints.whiterose.ac.uk,dspace.mit.edu,dash.harvard.edu,escholarship.org,digital.library.unt.edu,biblio.ugent.be,lirias.kuleuven.be,repository.ubn.ru.nl,scholarlypublications.universiteitleiden.nl,pure.uva.nl,diva-portal.org,urn.kb.se,helda.helsinki.fi,duo.uio.no,curis.ku.dk,pure.au.dk,openaccess.city.ac.uk,research-repository.st-andrews.ac.uk,publikationen.uni-tuebingen.de,archiv.ub.uni-heidelberg.de,edoc.ub.uni-muenchen.de,epub.ub.uni-muenchen.de,kups.ub.uni-koeln.de,opus4.kobv.de,serval.unil.ch,boris.unibe.ch,zora.uzh.ch,iris.unipi.it,iris.uniroma1.it,ruidera.uclm.es,digibug.ugr.es,repositorio.ucm.es,run.unl.pt,dialnet.unirioja.es,ri.conicet.gov.ar"</code> | Rebuilt |  |
| <code>histmersion.acquire.landing.browser-download-hosts</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;BROWSER&#95;DOWNLOAD&#95;HOSTS</code> | <code>"degruyter.com,degruyterbrill.com,mdpi.com,stockholmuniversitypress.se,brill.com,doiserbia.nb.rs"</code> | Rebuilt | PUBLISHERS THAT REFUSE SCRIPTS: no copy is fetched from them and their refusal is not worked around. When no copy of a GOLD (or diamond) open-access work was found and one of its open-access locations is on one of these hosts, the ingest adds one acquisition item (unless one already names the DOI): a download in the browser, with the location, the DOI, the licence and the ingest command. Checked 2026-10-23: degruyter.com/degruyterbrill.com give a script an empty PDF, mdpi.com and stockholmuniversitypress.se answer 403, brill.com's CDN refuses scripts, doiserbia.nb.rs's robots.txt disallows every agent but search engines. "" = none. |
| <code>histmersion.acquire.landing.deny-generators</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;DENY&#95;GENERATORS</code> | <code>"open journal systems,ojs,janeway,scholastica"</code> | Rebuilt | journal platforms: a publisher's page |
| <code>histmersion.acquire.landing.deny-host-words</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;DENY&#95;HOST&#95;WORDS</code> | <code>"press,journals,journal,books,ebooks,shop,store"</code> | Rebuilt | a host label that is or starts with one of these is a publisher's (a university press on a .edu), unless the host is in allow-hosts |
| <code>histmersion.acquire.landing.deny-hosts</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;DENY&#95;HOSTS</code> | <code>"elsevier.com,sciencedirect.com,cell.com,springer.com,springernature.com,nature.com,biomedcentral.com,wiley.com,onlinelibrary.wiley.com,tandfonline.com,taylorfrancis.com,routledge.com,sagepub.com,journals.sagepub.com,jstor.org,muse.jhu.edu,cambridge.org,academic.oup.com,oup.com,degruyter.com,degruyterbrill.com,brill.com,brepols.net,peeters-leuven.be,ieee.org,acm.org,science.org,pnas.org,annualreviews.org,karger.com,thieme-connect.com,emerald.com,iop.org,aip.org,acs.org,rsc.org,mdpi.com,frontiersin.org,plos.org,hindawi.com,scirp.org,ingentaconnect.com,cairn.info,persee.fr,openedition.org,researchgate.net,academia.edu,semanticscholar.org,scribd.com,google.com,books.google.com"</code> | Rebuilt |  |
| <code>histmersion.acquire.landing.deny-hosts-extra</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;DENY&#95;HOSTS&#95;EXTRA</code> | <code>""</code> | Rebuilt | further hosts to deny, ADDED to deny-hosts (set this in histmersion.conf to keep the list above and block more; setting deny-hosts itself replaces the whole list) |
| <code>histmersion.acquire.landing.enabled</code> | Flag | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.acquire.landing.generators</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;GENERATORS</code> | <code>"dspace,eprints,pure,invenio,islandora,samvera,hyrax,figshare,fedora,digital commons,bepress,opus,mycore,goobi"</code> | Rebuilt |  |
| <code>histmersion.acquire.landing.invenio-repositories</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;INVENIO&#95;REPOSITORIES</code> | <code>"https://works.hcommons.org=10.17613"</code> | Rebuilt | INVENIORDM REPOSITORIES besides Zenodo, as base URL=DOI prefix, comma-separated: a location on the base URL's host (/records/&lt;id&gt;, or OpenAlex's host:&lt;id&gt;) or a DOI under the prefix is read through the repository's own API (&lt;base URL&gt;/api/records/&lt;id&gt;/files), never its landing page (#176). "" = none. |
| <code>histmersion.acquire.landing.max-head-bytes</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;MAX&#95;HEAD&#95;BYTES</code> | <code>400000</code> | Rebuilt | the HTML prefix of a landing page that is read, in bytes |
| <code>histmersion.acquire.landing.max-pages</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;MAX&#95;PAGES</code> | <code>4</code> | Rebuilt | landing pages read per work, at most |
| <code>histmersion.acquire.landing.oa-publisher-hosts</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;LANDING&#95;OA&#95;PUBLISHER&#95;HOSTS</code> | <code>"ejournals.eu,ore.eu,open-research-europe.ec.europa.eu,publicera.kb.se"</code> | Rebuilt | OPEN-ACCESS PUBLISHERS (#2550) whose robots.txt and terms permit a script to download their OA PDFs: an open location (an OA index says so) on one of these hosts is read although it is a publisher's, for its citation&#95;pdf&#95;url and its OJS PDF galleys, on these hosts only — over deny-hosts, deny-host-words and deny-generators. Checked 2026-10-23: ejournals.eu (Jagiellonian University Press's journals; no robots.txt, nothing against scripts) ore.eu, open-research-europe.ec.europa.eu (Open Research Europe, CERN for the EC: CC licences, no robots.txt, terms say OA content is used under its licence) publicera.kb.se (the National Library of Sweden's OJS journal platform; robots.txt disallows only /cache/; checked 2026-12-04, its citation&#95;pdf&#95;url gives the PDF to a script) and left out: stockholmuniversitypress.se and mdpi.com (403 to a script, robots.txt included), brill.com (its CDN refuses scripts), degruyterbrill.com (reserves text and data mining, and gives a script an empty PDF), doiserbia.nb.rs (robots.txt disallows every agent but search engines), openedition.org (its PDF and ePub are for subscribing libraries; the HTML is free). Their OA works go to the acquire queue for a download in the browser. Add a host only after checking the same. |
| <code>histmersion.acquire.openalex.url</code> | Text |  | <code>"https://api.openalex.org"</code> | Rebuilt |  |
| <code>histmersion.acquire.pmc-dataset.url</code> | Text |  | <code>"https://pmc-oa-opendata.s3.amazonaws.com"</code> | Rebuilt | NCBI's PMC Article Datasets (the public AWS Open Data bucket that replaced the retired PMC OA web service and FTP): per-article metadata JSON naming the PDF and the JATS XML |
| <code>histmersion.acquire.public-user-agent</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;PUBLIC&#95;USER&#95;AGENT</code> | <code>"Histmersion (+https://github.com/histmersion/histmersion)"</code> | Rebuilt | what the PMC hosts see: the project and its repository, no e-mail and no personal data |
| <code>histmersion.acquire.recheck.attempts-kept</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;ATTEMPTS&#95;KEPT</code> | <code>20</code> | Rebuilt | the newest attempts kept per item, with what each provider answered |
| <code>histmersion.acquire.recheck.enabled</code> | Flag | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.acquire.recheck.every-days</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;EVERY&#95;DAYS</code> | <code>7</code> | Rebuilt | an item checked within this many days is left alone |
| <code>histmersion.acquire.recheck.give-up-checks</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;GIVE&#95;UP&#95;CHECKS</code> | <code>5</code> | Rebuilt | The agents keep retrying an item whose providers do not answer until this many checks in a row got no answer, or the first of them is this many days old, whichever comes first; then it waits for you. |
| <code>histmersion.acquire.recheck.give-up-days</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;GIVE&#95;UP&#95;DAYS</code> | <code>14</code> | Rebuilt |  |
| <code>histmersion.acquire.recheck.pass-minutes</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;PASS&#95;MINUTES</code> | <code>10</code> | Rebuilt | the minutes between two passes |
| <code>histmersion.acquire.recheck.per-day</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;PER&#95;DAY</code> | <code>40</code> | Rebuilt | A new fetcher generation (a fetcher added or removed, a plugin's settings or key changed) makes every item due again at once, within the caps below. at most this many items tried a (UTC) day |
| <code>histmersion.acquire.recheck.per-pass</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;PER&#95;PASS</code> | <code>3</code> | Rebuilt | …and this many per pass |
| <code>histmersion.acquire.recheck.retry-hours</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;RETRY&#95;HOURS</code> | <code>6</code> | Rebuilt | A check that got no answer (a rate limit, an upstream down, the converter refused) is due again this many hours later, not every-days: the scheduled passes try it again within their caps. |
| <code>histmersion.acquire.recheck.share-percent</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;RECHECK&#95;SHARE&#95;PERCENT</code> | <code>25</code> | Rebuilt | While the autopilot is on, its shared daily legal ingest allowance (agents.autopilot.ingest-per-day) counts the re-check's finds too. The watchers' ingest backlog comes first, and the re-check takes at most this percentage of the allowance, so the watchers' new finds keep the rest. |
| <code>histmersion.acquire.retraction-watch.csv-url</code> | Text |  | <code>"https://gitlab.com/crossref/retraction-watch-data/-/raw/main/retraction&#95;watch.csv"</code> | Rebuilt |  |
| <code>histmersion.acquire.semantic-scholar.api-key</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;SEMANTIC&#95;SCHOLAR&#95;API&#95;KEY</code> | credential: FromEnvironment | Rebuilt |  |
| <code>histmersion.acquire.semantic-scholar.url</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;SEMANTIC&#95;SCHOLAR&#95;URL</code> | <code>"https://api.semanticscholar.org/graph/v1"</code> | Rebuilt |  |
| <code>histmersion.acquire.spool-dir</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;SPOOL&#95;DIR</code> | <code>""</code> | Rebuilt | server-side scratch for fetched PDFs; empty = java.io.tmpdir |
| <code>histmersion.acquire.timeout-seconds</code> | Number | <code>HISTMERSION&#95;ACQUIRE&#95;TIMEOUT&#95;SECONDS</code> | <code>60</code> | Rebuilt |  |
| <code>histmersion.acquire.tls.extra-ca-file</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;TLS&#95;EXTRA&#95;CA&#95;FILE</code> | <code>""</code> | Rebuilt | a PEM file of further roots; "" = none |
| <code>histmersion.acquire.tls.fetch-missing-intermediates</code> | Flag | <code>HISTMERSION&#95;ACQUIRE&#95;TLS&#95;FETCH&#95;MISSING&#95;INTERMEDIATES</code> | <code>true</code> | Rebuilt | a server that sends only its own certificate: fetch the missing issuer from the certificate's AIA caIssuers link, as browsers do, and validate the completed chain against the same roots |
| <code>histmersion.acquire.tls.system-trust</code> | Flag | <code>HISTMERSION&#95;ACQUIRE&#95;TLS&#95;SYSTEM&#95;TRUST</code> | <code>false</code> | Rebuilt | also the OS roots: macOS system keychains (via &#96;security&#96;), Linux CA bundle |
| <code>histmersion.acquire.unpaywall.url</code> | Text |  | <code>"https://api.unpaywall.org/v2"</code> | Rebuilt |  |
| <code>histmersion.acquire.user-agent</code> | Text | <code>HISTMERSION&#95;ACQUIRE&#95;USER&#95;AGENT</code> | <code>"histmersion/0.1"</code> | Rebuilt |  |
| <code>histmersion.acquire.wikipedia.url</code> | Text |  | <code>"https://en.wikipedia.org/w/api.php"</code> | Rebuilt |  |
| <code>histmersion.acquire.zenodo.url</code> | Text |  | <code>"https://zenodo.org"</code> | Rebuilt | Zenodo's REST API (#1580): &#96;/api/records/&lt;id&gt;&#96; names an open record's files, so a Zenodo record page that an OA index gives as the "PDF" is resolved to its PDF |
| <code>histmersion.agents.allowance-check-seconds</code> | Number |  | <code>60</code> | Rebuilt | how often a run paused for an allowance is checked and resumed |
| <code>histmersion.agents.allowances</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ALLOWANCES</code> | <code>""</code> | Rebuilt | Rolling-window caps per model or per provider ("&lt;provider&gt;:&#42;"), each with a reserve: a model is used only while every limit covering it has more than its reserve left, else the chain's next one is. "&lt;target&gt; = &lt;amount&gt; tokens&#124;usd/&lt;window&gt;, …, reserve &lt;n&gt;%; &lt;target&gt; = …" window: 5h, 7d, day, week, month e.g. "claude-code:&#42; = 2M tokens/5h, 20M tokens/7d, reserve 20%; anthropic:claude-sonnet-4-5 = 5 usd/day" An allowance saved with &#96;histmersion agent allowance&#96; (or the web UI) for the same target wins. |
| <code>histmersion.agents.approvals.article-filter</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;APPROVE&#95;FILTER</code> | <code>"manual"</code> | Rebuilt | infer-filter: a person approves an article's inferred coverage filter before it is recorded |
| <code>histmersion.agents.approvals.article-plan</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;APPROVE&#95;ARTICLE&#95;PLAN</code> | <code>"manual"</code> | Rebuilt | The checked auto approvals (the autopilot): the managers' supervisor decides an open approval of these kinds by code checks, records the decision ("autopilot: …" note, a manager event, a worklog line) and applies it as a person's would. article-publish takes &#96;checked&#96; for this (its &#96;auto&#96; approves in the run, unchecked). A manager's own &#96;autoApprove&#96; setting wins for its runs. propose-articles: auto = approved when every slug is free and every filter returns min-sources |
| <code>histmersion.agents.approvals.article-publish</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;APPROVE&#95;PUBLISH</code> | <code>"manual"</code> | Rebuilt | compile-article: the run waits for a person before writing the article |
| <code>histmersion.agents.approvals.auto-wait</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;APPROVALS&#95;AUTO&#95;WAIT</code> | <code>0</code> | Rebuilt | decide-by delay in seconds for automatic kinds; zero supplies no deadline |
| <code>histmersion.agents.approvals.auto.articles-per-goal-per-day</code> | Number |  | <code>6</code> | Rebuilt | planned articles of one research area approved automatically a UTC day |
| <code>histmersion.agents.approvals.auto.goal-plans-backlog-share</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;GOAL&#95;PLANS&#95;BACKLOG&#95;SHARE</code> | <code>0</code> | Rebuilt | The caps scaled to the backlog: with a share above 0 a day's cap is max(cap, ceil(open approvals of the kind x share)), never above the ceiling; 0 keeps the fixed cap. 0.34 drains a backlog in about 3 days. |
| <code>histmersion.agents.approvals.auto.goal-plans-ceiling</code> | Number |  | <code>50</code> | Rebuilt |  |
| <code>histmersion.agents.approvals.auto.goal-plans-per-day</code> | Number |  | <code>5</code> | Rebuilt | goal plans approved automatically a UTC day |
| <code>histmersion.agents.approvals.auto.max-goal-depth</code> | Number |  | <code>2</code> | Rebuilt | a plan proposes sub-goals only for a goal less deep than this (0 = a root goal) |
| <code>histmersion.agents.approvals.auto.per-tick</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;APPROVALS&#95;PER&#95;TICK</code> | <code>50</code> | Rebuilt | open approvals the checks look at in one managers' tick (the rest the next) |
| <code>histmersion.agents.approvals.auto.publish-backlog-share</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;PUBLISH&#95;BACKLOG&#95;SHARE</code> | <code>0</code> | Rebuilt |  |
| <code>histmersion.agents.approvals.auto.publish-ceiling</code> | Number |  | <code>50</code> | Rebuilt |  |
| <code>histmersion.agents.approvals.auto.publish-min-sources</code> | Number |  | <code>3</code> | Rebuilt | a draft is published only when its filter returns at least this many sources |
| <code>histmersion.agents.approvals.auto.publish-per-day</code> | Number |  | <code>10</code> | Rebuilt | drafts published automatically a UTC day (the rest wait) |
| <code>histmersion.agents.approvals.edges</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;APPROVE&#95;EDGES</code> | <code>"manual"</code> | Rebuilt | agent-proposed challenges/refutes/updates/superseded&#95;by edges |
| <code>histmersion.agents.approvals.goal-plan</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;APPROVE&#95;GOAL&#95;PLAN</code> | <code>"manual"</code> | Rebuilt | plan-goal: auto = approved when it proposes something (sub-goals only above max-goal-depth) |
| <code>histmersion.agents.approvals.list-limit</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;APPROVALS&#95;LIST&#95;LIMIT</code> | <code>50</code> | Rebuilt | default number of approvals in a page |
| <code>histmersion.agents.approvals.list-most</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;APPROVALS&#95;LIST&#95;MOST</code> | <code>500</code> | Rebuilt | maximum page or bulk-decision selection |
| <code>histmersion.agents.approvals.note-limit</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;APPROVALS&#95;NOTE&#95;LIMIT</code> | <code>2000</code> | Rebuilt | maximum characters retained in a decision note |
| <code>histmersion.agents.approvals.status-change</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;APPROVE&#95;STATUS</code> | <code>"manual"</code> | Rebuilt | any agent-proposed status beyond unassessed -&gt; current/foundational |
| <code>histmersion.agents.auto-enrich</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;AUTO&#95;ENRICH</code> | <code>true</code> | Rebuilt | every source an ingest brings in becomes an item of the enrich manager (managers off: a run at once) |
| <code>histmersion.agents.autopilot.backup-hours</code> | Number |  | <code>24</code> | Rebuilt | a backup this often (backups.keep prunes as usual); 0 = never |
| <code>histmersion.agents.autopilot.digest-hour</code> | Number |  | <code>7</code> | Rebuilt | Once a day, after this UTC hour, ONE digest of everything waiting for a person goes to the worklog (the open approvals by kind, the items held for a person); -1 = never. &#96;histmersion agent digest&#96; shows it live. |
| <code>histmersion.agents.autopilot.ensure-minutes</code> | Number |  | <code>5</code> | Rebuilt | how often every goal's managers and status are looked at |
| <code>histmersion.agents.autopilot.extend-min-new</code> | Number |  | <code>3</code> | Rebuilt | the review manager's extend-min-new while the autopilot is on (when it sets none) |
| <code>histmersion.agents.autopilot.finished-watch-cron</code> | Text |  | <code>"@monthly"</code> | Rebuilt | the watcher of a reviewed goal (new sources, currency check) |
| <code>histmersion.agents.autopilot.focus-queue-shown</code> | Number |  | <code>10</code> | Rebuilt | how many waiting goals the status lists, in the order they would become active |
| <code>histmersion.agents.autopilot.focus-ratio</code> | Number |  | <code>3</code> | Rebuilt | enrich/review: this many items of active goals to one of any other goal (0 = active goals only while they have any) |
| <code>histmersion.agents.autopilot.ingest-backlog-share</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;INGEST&#95;BACKLOG&#95;SHARE</code> | <code>0</code> | Rebuilt | ingest-per-day scaled to the watchers' ingest backlog: max(ingest-per-day, ceil(backlog x share)), at most the ceiling (0 = the fixed cap) |
| <code>histmersion.agents.autopilot.ingest-ceiling</code> | Number |  | <code>100</code> | Rebuilt |  |
| <code>histmersion.agents.autopilot.ingest-per-day</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;AUTOPILOT&#95;INGEST&#95;PER&#95;DAY</code> | <code>20</code> | Rebuilt | legal open-access ingests of ALL watchers together a UTC day (0 = no shared cap) |
| <code>histmersion.agents.autopilot.lint-hours</code> | Number |  | <code>24</code> | Rebuilt | the safe &#96;lint --fix&#96; repairs this often; 0 = never |
| <code>histmersion.agents.autopilot.max-active-goals</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;AUTOPILOT&#95;MAX&#95;ACTIVE&#95;GOALS</code> | <code>8</code> | Rebuilt | The focus: at most this many unfinished goals are ACTIVE for model work at a time (their plans, proposals, compiles, reviews and sweeps run); the others wait, their model-using items held with the reason &#96;focus&#96; (nothing is cancelled; runs in flight finish). Chosen finish-first: articles to review, then articles to compile, then goals with enough sources, then the rest — a parent's sub-goals before goals elsewhere, then a person's priority, then the oldest. 0 = no cap. A person's &#96;histmersion agent autopilot focus max &lt;n&gt;&#96; overrides it (kept in the database). |
| <code>histmersion.agents.autopilot.max-open-sub-goals</code> | Number |  | <code>5</code> | Rebuilt | a goal plan is auto-approved only while its goal is active and its unfinished sub-goals plus the new ones stay within this |
| <code>histmersion.agents.autopilot.max-unfinished-goals</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;AUTOPILOT&#95;MAX&#95;UNFINISHED&#95;GOALS</code> | <code>10</code> | Rebuilt | Goal plans wait while more goals with an approved plan than this are unfinished (not reviewed or done): no plan-goal run starts for an unplanned goal and no open goal plan is decided by code; a person may still approve one. 0 = no limit. |
| <code>histmersion.agents.autopilot.next-article-hours</code> | Number |  | <code>24</code> | Rebuilt | New articles once the current ones are done (#3763): a goal whose articles are all compiled and passed review gets its next proposal (through the article-plan approvals), at most once per this many hours after its last proposal settled; while it has an article in progress no proposal starts. 0 = never by itself. |
| <code>histmersion.agents.autopilot.seed-cron</code> | Text |  | <code>"@weekly"</code> | Rebuilt | a new seeding manager's cron (its next propose-articles), spread the same way |
| <code>histmersion.agents.autopilot.stall-days</code> | Number |  | <code>3</code> | Rebuilt | the stall report (&#96;histmersion agent stalls&#96;): no progress in this many days is a stall |
| <code>histmersion.agents.autopilot.watch-cron</code> | Text |  | <code>"@weekly"</code> | Rebuilt | a new watcher's cron, spread per goal over the hours and the week |
| <code>histmersion.agents.autopilot.watch-ingest-per-day</code> | Number |  | <code>5</code> | Rebuilt | a watcher's own cap when the autopilot creates it |
| <code>histmersion.agents.budgets.cache-read-weight</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CACHE&#95;READ&#95;WEIGHT</code> | <code>0.1</code> | Rebuilt | How much a cached input token counts toward run-tokens: a cache read re-sends the prompt prefix every turn at about a tenth of the price (Anthropic 0.1x; OpenAI 0.1-0.5x), so counted in full it made a tool-heavy reviewer look 4x its cost. Uncached input, cache writes and output count 1. |
| <code>histmersion.agents.budgets.call-overhead-tokens</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CALL&#95;OVERHEAD&#95;TOKENS</code> | <code>1024</code> | Rebuilt | tokens a provider adds to each call, reserved on top of the bytes sent |
| <code>histmersion.agents.budgets.daily-usd</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;DAILY&#95;USD</code> | <code>10</code> | Rebuilt | all runs, per UTC day |
| <code>histmersion.agents.budgets.monthly-usd</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;MONTHLY&#95;USD</code> | <code>150</code> | Rebuilt | all runs, per UTC month |
| <code>histmersion.agents.budgets.pipeline-run-tokens</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;PIPELINE&#95;RUN&#95;TOKENS</code> | <code>"review-article=1200000"</code> | Rebuilt | A pipeline's own run-tokens default, "pipeline=tokens, …" (a run's --budget-tokens still wins). review-article: done runs 2026-10-01..10 used 521k budget tokens at the median, 705k at p90, 1.06M at most (fix, 3 rounds) — 1.2M lets every one of them finish. |
| <code>histmersion.agents.budgets.run-tokens</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;RUN&#95;TOKENS</code> | <code>400000</code> | Rebuilt | per run, budget tokens (below), unless the run asks for another |
| <code>histmersion.agents.budgets.run-usd</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;RUN&#95;USD</code> | <code>2</code> | Rebuilt | per run, unless the run asks for another |
| <code>histmersion.agents.compile.draft-max-tokens</code> | Number |  | <code>16000</code> | Rebuilt | output tokens of the writer's call (a whole article) |
| <code>histmersion.agents.compile.max-claims</code> | Number |  | <code>12</code> | Rebuilt | claims kept per source |
| <code>histmersion.agents.compile.max-sources</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;COMPILE&#95;MAX&#95;SOURCES</code> | <code>20</code> | Rebuilt | sources of the filter read (one extraction call each) |
| <code>histmersion.agents.compile.record-chars</code> | Number |  | <code>12000</code> | Rebuilt | of each source's record an extraction sees |
| <code>histmersion.agents.compile.review</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;COMPILE&#95;REVIEW</code> | <code>true</code> | Rebuilt | chain a review-article run with fix after writing |
| <code>histmersion.agents.doctor-timeout-seconds</code> | Number |  | <code>10</code> | Rebuilt | &#96;agent doctor&#96;: per request (model listing, claude --version) |
| <code>histmersion.agents.enabled</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;ENABLED</code> | <code>false</code> | SetOnce(AgentPool) |  |
| <code>histmersion.agents.enrich.guards.century-gap-years</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;ENRICH&#95;CENTURY&#95;GAP&#95;YEARS</code> | <code>500</code> | Rebuilt | A year below 100 is taken for a century stored as a year ("11th century" -&gt; 11) when the finding mentions a century, or when the source's own period starts at least this many years after it. A year the claim, quote or period name states with its era ("79 CE", "AD 79") is valid. |
| <code>histmersion.agents.enrich.guards.min-placed-share</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;ENRICH&#95;MIN&#95;PLACED&#95;SHARE</code> | <code>0.5</code> | Rebuilt | Share (0..1) of the findings that NAME a place whose place must resolve in the gazetteer; below it the answer is asked again with the unresolved names listed. A finding with no place (a non-spatial claim) does not count. 0 = off. |
| <code>histmersion.agents.enrich.guards.pointer-phrases</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ENRICH&#95;POINTER&#95;PHRASES</code> | <code>"this date, around this date, the next column, the previous column, the table above, the table below, as listed"</code> | Rebuilt | A claim containing one of these (comma-separated, whole words, any case) only makes sense next to the table it came from: it is sent back to name the date or event instead. |
| <code>histmersion.agents.enrich.head-chars</code> | Number |  | <code>6000</code> | Rebuilt | body excerpt the metadata/classify steps see |
| <code>histmersion.agents.enrich.max-windows</code> | Number |  | <code>4</code> | Rebuilt | windows sent per run (by heading where there is a TOC) |
| <code>histmersion.agents.enrich.upstream</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;ENRICH&#95;UPSTREAM</code> | <code>true</code> | Rebuilt | OpenAlex/Crossref metadata check, refs and assess (network) |
| <code>histmersion.agents.enrich.window-chars</code> | Number |  | <code>12000</code> | Rebuilt | one findings window of the body |
| <code>histmersion.agents.infer-filter.cited-shown</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;INFER&#95;FILTER&#95;CITED&#95;SHOWN</code> | <code>40</code> | Rebuilt | cited sources the model is shown by title |
| <code>histmersion.agents.infer-filter.excerpt-chars</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;INFER&#95;FILTER&#95;EXCERPT&#95;CHARS</code> | <code>4000</code> | Rebuilt | characters of the article's text the model is shown |
| <code>histmersion.agents.infer-filter.max-hits</code> | Number |  | <code>300</code> | Rebuilt | …and at most this many (narrower is a sharper filter) |
| <code>histmersion.agents.infer-filter.min-cited-share</code> | Number |  | <code>0.6</code> | Rebuilt | and at least this share (0..1) of the sources the article cites |
| <code>histmersion.agents.infer-filter.min-hits</code> | Number |  | <code>3</code> | Rebuilt | it returns at least this many sources… |
| <code>histmersion.agents.infer-filter.sample</code> | Number |  | <code>5</code> | Rebuilt | sources it returns that the article does not cite, shown with the proposal |
| <code>histmersion.agents.lease.renew-every-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;LEASE&#95;RENEW&#95;SECONDS</code> | <code>5</code> | Rebuilt | the supervisor's renewal and queue pass interval, shorter than ttl-seconds |
| <code>histmersion.agents.lease.stop-grace-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;LEASE&#95;STOP&#95;GRACE&#95;SECONDS</code> | <code>15</code> | Rebuilt | how long owned runs may take to stop before maintenance is refused |
| <code>histmersion.agents.lease.ttl-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;LEASE&#95;TTL&#95;SECONDS</code> | <code>30</code> | Rebuilt | how long the agents' current lease tenure lasts after renewal |
| <code>histmersion.agents.managers.backoff-minutes</code> | Number |  | <code>15</code> | Rebuilt | a failed run's item waits this × 2^failures (at most max-backoff-minutes) |
| <code>histmersion.agents.managers.daily-usd</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;MANAGERS&#95;DAILY&#95;USD</code> | <code>0</code> | Rebuilt | Every manager's own daily cap (a manager's dailyUsd wins): no run starts once its runs' METERED spend this UTC day reaches it. Plan-billed calls (claude-code/codex plans) cost 0 USD and never count; their tokens are shown beside it. 0 = no cap of its own (agents.budgets.daily-usd still caps every run). |
| <code>histmersion.agents.managers.enabled</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;MANAGERS</code> | <code>true</code> | Rebuilt | the supervisor (only while agents are enabled; a manager is also paused by itself) |
| <code>histmersion.agents.managers.enrich.max-runs</code> | Number |  | <code>4</code> | Rebuilt | its runs at once (agents.max-concurrent-runs still caps every run) |
| <code>histmersion.agents.managers.keep-events-days</code> | Number |  | <code>90</code> | Rebuilt | manager events older than this are deleted (0 = keep all) |
| <code>histmersion.agents.managers.max-backoff-minutes</code> | Number |  | <code>360</code> | Rebuilt |  |
| <code>histmersion.agents.managers.max-failures</code> | Number |  | <code>3</code> | Rebuilt | failed runs of one item before it is stopped (with a task) |
| <code>histmersion.agents.managers.review.cooldown-minutes</code> | Number |  | <code>30</code> | Rebuilt | between two runs of one article |
| <code>histmersion.agents.managers.review.extend-cooldown-days</code> | Number |  | <code>14</code> | Rebuilt | at most one extension per article in this many days |
| <code>histmersion.agents.managers.review.extend-min-new</code> | Number |  | <code>0</code> | Rebuilt | an article whose filter returns this many sources it neither cites nor reasons gets an article-extend item (0 = never) |
| <code>histmersion.agents.managers.review.infer-filter</code> | Flag |  | <code>true</code> | Rebuilt | an article without a coverage filter gets an infer-filter item before its review |
| <code>histmersion.agents.managers.review.low-water</code> | Number |  | <code>2</code> | Rebuilt | refill the pending items when fewer than this remain |
| <code>histmersion.agents.managers.review.max-runs</code> | Number |  | <code>2</code> | Rebuilt | its runs at once: queued, running, waiting, or paused to resume by itself |
| <code>histmersion.agents.managers.review.max-runs-per-article</code> | Number |  | <code>3</code> | Rebuilt | runs of one article before it is stopped with a task |
| <code>histmersion.agents.managers.review.no-progress-runs</code> | Number |  | <code>2</code> | Rebuilt | stop when the open MAJORs have not gone down over this many runs |
| <code>histmersion.agents.managers.review.refill-batch</code> | Number |  | <code>10</code> | Rebuilt | items a refill adds at most |
| <code>histmersion.agents.managers.review.reopen-limit</code> | Number |  | <code>2</code> | Rebuilt | stop when a finding was reopened this often (or escalated) |
| <code>histmersion.agents.managers.review.rounds</code> | Number |  | <code>3</code> | Rebuilt | review-article rounds of each run (fix on) |
| <code>histmersion.agents.managers.review.stale-after-days</code> | Number |  | <code>90</code> | Rebuilt | a converged article is due again after this many days, or when its filter gained sources (0 = never) |
| <code>histmersion.agents.managers.review.stale-scan-minutes</code> | Number |  | <code>60</code> | Rebuilt | how often the stale articles are looked for (each costs a count of its filter) |
| <code>histmersion.agents.managers.seed.max-runs</code> | Number |  | <code>1</code> | Rebuilt | its runs at once (a compile run waits for its publish approval) |
| <code>histmersion.agents.managers.tick-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;MANAGERS&#95;TICK</code> | <code>30</code> | Rebuilt | how often the managers look at their items (and when a run settles) |
| <code>histmersion.agents.managers.watch.auto-ingest-per-day</code> | Number |  | <code>5</code> | Rebuilt | opted in: at most this many ingests a UTC day (a watcher's own setting wins) |
| <code>histmersion.agents.managers.watch.cron</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;WATCH&#95;CRON</code> | <code>"@weekly"</code> | Rebuilt | a new watcher's cron (five fields in UTC, or @daily/@weekly/@monthly) |
| <code>histmersion.agents.managers.watch.drain-per-tick</code> | Number |  | <code>3</code> | Rebuilt | past the day's cap a legal open-access pick waits in the watcher's ingest backlog (never the acquisition list, which keeps only works with no legal copy); a tick ingests at most this many of it |
| <code>histmersion.agents.managers.watch.max-runs</code> | Number |  | <code>1</code> | Rebuilt | its runs at once |
| <code>histmersion.agents.max-concurrent-runs</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;MAX&#95;CONCURRENT&#95;RUNS</code> | <code>4</code> | SetOnce(AgentPoolSize) | agent runs executing at once |
| <code>histmersion.agents.max-llm-calls-in-flight</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;MAX&#95;LLM&#95;CALLS</code> | <code>4</code> | SetOnce(LlmCalls) | LLM requests at once across every run (parallel steps count) |
| <code>histmersion.agents.plan.max-queries</code> | Number |  | <code>8</code> | Rebuilt |  |
| <code>histmersion.agents.plan.max-sub-goals</code> | Number |  | <code>8</code> | Rebuilt |  |
| <code>histmersion.agents.plan.max-works</code> | Number |  | <code>15</code> | Rebuilt |  |
| <code>histmersion.agents.plan.query-chars</code> | Number |  | <code>200</code> | Rebuilt |  |
| <code>histmersion.agents.prices</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;PRICES</code> | <code>""</code> | Rebuilt | USD per million tokens, keyed by the model id the PROVIDER reports: "&lt;model&gt;=&lt;input&gt;/&lt;output&gt;&#91;/&lt;cache-read&gt;/&lt;cache-write&gt;&#93;; &lt;model&gt;=…" e.g. "qwen2.5-coder:32b=0/0" for a free local model. An unpriced model is refused. |
| <code>histmersion.agents.prompts-dir</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;PROMPTS&#95;DIR</code> | <code>""</code> | Rebuilt | overrides bundled prompts file by file (mirrors the bundled agents/ tree) |
| <code>histmersion.agents.providers.anthropic.api-key</code> | Text | <code>ANTHROPIC&#95;API&#95;KEY</code> | credential: FromEnvironment | Rebuilt |  |
| <code>histmersion.agents.providers.anthropic.base-url</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ANTHROPIC&#95;URL</code> | <code>"https://api.anthropic.com"</code> | Rebuilt |  |
| <code>histmersion.agents.providers.anthropic.strict-tools</code> | Flag |  | <code>false</code> | Rebuilt | Claude has no strict tool mode; ignored |
| <code>histmersion.agents.providers.anthropic.timeout-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;ANTHROPIC&#95;TIMEOUT</code> | <code>600</code> | Rebuilt |  |
| <code>histmersion.agents.providers.claude-code.allow-non-loopback</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;ALLOW&#95;NON&#95;LOOPBACK</code> | <code>false</code> | Rebuilt | refused while the server listens beyond loopback (others could spend your plan) |
| <code>histmersion.agents.providers.claude-code.command</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;COMMAND</code> | <code>"claude"</code> | Rebuilt | an absolute path when the server's PATH lacks it (LaunchAgents) |
| <code>histmersion.agents.providers.claude-code.config-dir</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;CONFIG&#95;DIR</code> | <code>""</code> | Rebuilt | a CLAUDE&#95;CONFIG&#95;DIR of its own ("" = ~/.claude); log in there once |
| <code>histmersion.agents.providers.claude-code.disable-slash-commands</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;DISABLE&#95;SLASH&#95;COMMANDS</code> | <code>true</code> | Rebuilt | --disable-slash-commands: no skill or slash command is loaded. A role's skills are inlined in its generated prompt, and a main-thread --agent gets no &#96;skills:&#96; preload anyway (§3a P4). |
| <code>histmersion.agents.providers.claude-code.extra-args</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;EXTRA&#95;ARGS</code> | <code>""</code> | Rebuilt | appended to every call (your settings files stay out: --setting-sources "") |
| <code>histmersion.agents.providers.claude-code.limit-cooldown-minutes</code> | Number |  | <code>60</code> | Rebuilt | after "usage limit reached" with no reset time, skip the model this long |
| <code>histmersion.agents.providers.claude-code.mcp-url</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;MCP&#95;URL</code> | <code>""</code> | Rebuilt | the agent MCP endpoint as the CLI reaches it ("" = public-url + /mcp/agent) |
| <code>histmersion.agents.providers.claude-code.timeout-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;TIMEOUT</code> | <code>1800</code> | Rebuilt | one &#96;claude -p&#96; call, tool turns included |
| <code>histmersion.agents.providers.claude-code.use-api-key</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;USE&#95;API&#95;KEY</code> | <code>false</code> | Rebuilt | false: ANTHROPIC&#95;API&#95;KEY/AUTH&#95;TOKEN are removed from its environment |
| <code>histmersion.agents.providers.codex.app-server</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;APP&#95;SERVER</code> | <code>true</code> | Rebuilt | read the plan's windows with &#96;codex app-server&#96; (account/rateLimits/read; spends nothing) |
| <code>histmersion.agents.providers.codex.base-instructions</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;BASE&#95;INSTRUCTIONS</code> | <code>"lean"</code> | Rebuilt | lean: the generated home's model&#95;instructions&#95;file (agents/&#95;shared/codex-base-instructions.md, ~1k chars) replaces Codex's built-in ~21k-char base prompt on every request; builtin: Codex's own |
| <code>histmersion.agents.providers.codex.command</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;COMMAND</code> | <code>"codex"</code> | Rebuilt |  |
| <code>histmersion.agents.providers.codex.home</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;HOME</code> | <code>""</code> | Rebuilt | CODEX&#95;HOME of the runs ("" = &lt;runtimes dir&gt;/codex/home) |
| <code>histmersion.agents.providers.codex.keep-sessions-days</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;KEEP&#95;SESSIONS&#95;DAYS</code> | <code>14</code> | Rebuilt | RETENTION of the runs' Codex home (#2582): every &#96;codex exec&#96; leaves a session transcript (sessions/…/rollout-&#42;.jsonl) and grows its SQLite state; a run needs none of an earlier run's. A pass deletes transcripts older than keep-sessions-days and vacuums the &#42;.sqlite files — only while no Codex run or plan read uses the home (it skips otherwise), at most every retention-every-hours, after a step. The login (auth.json), config and profiles are never touched. 0 = keep every transcript |
| <code>histmersion.agents.providers.codex.retention-every-hours</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;RETENTION&#95;EVERY&#95;HOURS</code> | <code>24</code> | Rebuilt | 0 = no automatic pass |
| <code>histmersion.agents.providers.codex.sqlite</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;SQLITE</code> | <code>"sqlite3"</code> | Rebuilt | the executable the vacuum runs (absent: the vacuum is skipped, said in the log) |
| <code>histmersion.agents.providers.codex.timeout-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;TIMEOUT</code> | <code>1800</code> | Rebuilt |  |
| <code>histmersion.agents.providers.codex.tool-output-tokens</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;TOOL&#95;OUTPUT&#95;TOKENS</code> | <code>6000</code> | Rebuilt | &#96;tool&#95;output&#95;token&#95;limit&#96; of the generated home: what one tool output (a code-mode &#96;exec&#96; batch of calls) may put in the context; 0 = the model's own (10000 tokens) |
| <code>histmersion.agents.providers.codex.use-api-key</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;USE&#95;API&#95;KEY</code> | <code>false</code> | Rebuilt | false: OPENAI&#95;API&#95;KEY/CODEX&#95;API&#95;KEY are removed from its environment |
| <code>histmersion.agents.providers.codex.vacuum</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;VACUUM</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.agents.providers.codex.vacuum-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CODEX&#95;VACUUM&#95;SECONDS</code> | <code>600</code> | Rebuilt | the longest one file's vacuum may take (its output and stop under plugin-host.tools.sqlite3) |
| <code>histmersion.agents.providers.local.api-key</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;LOCAL&#95;API&#95;KEY</code> | credential: FromEnvironment | Rebuilt |  |
| <code>histmersion.agents.providers.local.base-url</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;LOCAL&#95;URL</code> | <code>"http://127.0.0.1:11434/v1"</code> | Rebuilt |  |
| <code>histmersion.agents.providers.local.strict-tools</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;LOCAL&#95;STRICT&#95;TOOLS</code> | <code>false</code> | Rebuilt | most local servers reject or ignore &#96;strict&#96; |
| <code>histmersion.agents.providers.local.timeout-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;LOCAL&#95;TIMEOUT</code> | <code>1800</code> | Rebuilt | a large local model on a laptop is slow |
| <code>histmersion.agents.providers.openai.api-key</code> | Text | <code>OPENAI&#95;API&#95;KEY</code> | credential: FromEnvironment | Rebuilt |  |
| <code>histmersion.agents.providers.openai.base-url</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;OPENAI&#95;URL</code> | <code>"https://api.openai.com/v1"</code> | Rebuilt |  |
| <code>histmersion.agents.providers.openai.strict-tools</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;OPENAI&#95;STRICT&#95;TOOLS</code> | <code>true</code> | Rebuilt | OpenAI strict function calling (schemas normalised for it) |
| <code>histmersion.agents.providers.openai.timeout-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;OPENAI&#95;TIMEOUT</code> | <code>600</code> | Rebuilt |  |
| <code>histmersion.agents.providers.opencode.chatgpt-login</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;OPENCODE&#95;CHATGPT&#95;LOGIN</code> | <code>false</code> | Rebuilt | its openai/&#42; models are signed in with a ChatGPT plan (they then draw on that pool) |
| <code>histmersion.agents.providers.opencode.command</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;OPENCODE&#95;COMMAND</code> | <code>"opencode"</code> | Rebuilt |  |
| <code>histmersion.agents.providers.opencode.timeout-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;OPENCODE&#95;TIMEOUT</code> | <code>1800</code> | Rebuilt |  |
| <code>histmersion.agents.quota.chatgpt-plan.floors</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CHATGPT&#95;PLAN&#95;FLOORS</code> | <code>"300m=25, 10080m=20"</code> | Rebuilt |  |
| <code>histmersion.agents.quota.chatgpt-plan.max-calls-in-flight</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CHATGPT&#95;PLAN&#95;CALLS</code> | <code>1</code> | Rebuilt |  |
| <code>histmersion.agents.quota.chatgpt-plan.refresh-every-minutes</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CHATGPT&#95;PLAN&#95;REFRESH&#95;EVERY&#95;MINUTES</code> | <code>30</code> | Rebuilt | The same schedule for the ChatGPT plan; its app-server read spends nothing, so it may run more often. 0 = only when a run waits (or every poll-seconds while one asks). |
| <code>histmersion.agents.quota.claude-plan.floors</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;PLAN&#95;FLOORS</code> | <code>"five&#95;hour=25, seven&#95;day=25"</code> | Rebuilt |  |
| <code>histmersion.agents.quota.claude-plan.max-calls-in-flight</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;PLAN&#95;CALLS</code> | <code>1</code> | Rebuilt |  |
| <code>histmersion.agents.quota.claude-plan.probe-max-tokens</code> | Number |  | <code>16</code> | Rebuilt | CLAUDE&#95;CODE&#95;MAX&#95;OUTPUT&#95;TOKENS of the probe |
| <code>histmersion.agents.quota.claude-plan.probe-model</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;PLAN&#95;PROBE&#95;MODEL</code> | <code>"haiku"</code> | Rebuilt |  |
| <code>histmersion.agents.quota.claude-plan.probe-timeout-seconds</code> | Number |  | <code>120</code> | Rebuilt |  |
| <code>histmersion.agents.quota.claude-plan.refresh</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;PLAN&#95;REFRESH</code> | <code>"auto"</code> | Rebuilt | A run that wants the pool while its reading is stale (or missing) takes a fresh one first, at most once per stale-minutes: auto &#124; probe &#124; off. Claude Code has no non-generating read, so auto = probe: one &#96;claude -p&#96; turn on probe-model ("quota", no tools, a few output tokens); off = wait for a run's own reading (a pool paused on a stale reading then waits for the reset). |
| <code>histmersion.agents.quota.claude-plan.refresh-every-minutes</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;PLAN&#95;REFRESH&#95;EVERY&#95;MINUTES</code> | <code>180</code> | Rebuilt | Also read it on a schedule, so the scheduler's pool decisions use current numbers: every this many minutes while the autopilot is on and queued work wants the pool (a probe as above; a reading any run took meanwhile counts). 0 = only when a run waits. |
| <code>histmersion.agents.quota.default-floor</code> | Number |  | <code>10</code> | Rebuilt | the floor of a window with none of its own |
| <code>histmersion.agents.quota.fallthrough</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;FALLTHROUGH</code> | <code>""</code> | Rebuilt | roles whose chain may fall from a plan below its floor to a PAID key (others pause) |
| <code>histmersion.agents.quota.margin</code> | Number |  | <code>10</code> | Rebuilt | a stale reading lets a run go on only with this many points to spare |
| <code>histmersion.agents.quota.poll-seconds</code> | Number |  | <code>60</code> | Rebuilt | at most one codex app-server read per this many seconds, by runs (views read none) |
| <code>histmersion.agents.quota.stale-minutes</code> | Number |  | <code>10</code> | Rebuilt | a reading older than this is unknown |
| <code>histmersion.agents.review.article-chars</code> | Number |  | <code>60000</code> | Rebuilt | article body sent to the panel (longer is cut, flagged, never revised) |
| <code>histmersion.agents.review.backlog-chars</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;REVIEW&#95;BACKLOG&#95;CHARS</code> | <code>1500</code> | Rebuilt | the most characters of an article's one backlog item listing its open MAJORs |
| <code>histmersion.agents.review.critique-pairs</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;REVIEW&#95;CRITIQUE&#95;PAIRS</code> | <code>40</code> | Rebuilt | open pairs on a cited work a full pass's skeptic rules on (the most relevant; the rest named only, for the next run) |
| <code>histmersion.agents.review.critique-reasoned</code> | Number |  | <code>40</code> | Rebuilt | reasoned pairs (with their stored reasons) its brief lists, one line each |
| <code>histmersion.agents.review.final-panel</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;REVIEW&#95;FINAL&#95;PANEL</code> | <code>"clear"</code> | Rebuilt | a full panel after fixing: clear (only when no MAJOR is open) &#124; always &#124; never |
| <code>histmersion.agents.review.fixer-max-tokens</code> | Number |  | <code>16000</code> | Rebuilt | output tokens per fixer call (its answer is a list of edits) |
| <code>histmersion.agents.review.fixer-turns-cap</code> | Number |  | <code>40</code> | Rebuilt | …at most this many |
| <code>histmersion.agents.review.fixer-turns-per-finding</code> | Number |  | <code>1</code> | Rebuilt | the fixer's turns: its max-turns + this per major or factual minor finding… |
| <code>histmersion.agents.review.ledger-closed-lines</code> | Number |  | <code>60</code> | Rebuilt | closed findings of the review ledger a prompt shows, one line each (the newest) |
| <code>histmersion.agents.review.max-rounds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;REVIEW&#95;ROUNDS</code> | <code>3</code> | Rebuilt | review-article passes (a full panel, then a verification pass per fix) unless a run asks for fewer |
| <code>histmersion.agents.review.recheck-turns</code> | Number |  | <code>6</code> | Rebuilt | a verification pass's re-check: this + 1 per finding, at most the agent's max-turns |
| <code>histmersion.agents.review.rounds-cap</code> | Number |  | <code>5</code> | Rebuilt | the most rounds a run may ask for |
| <code>histmersion.agents.review.spot-checks</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;REVIEW&#95;SPOT&#95;CHECKS</code> | <code>3</code> | Rebuilt | a full pass's rules reviewer: cited claims it must check by a get&#95;source/passages call (fewer when fewer sources are cited; 0 = not enforced) |
| <code>histmersion.agents.roles.cold-reader</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ROLE&#95;COLD&#95;READER</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.agents.roles.extractor</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ROLE&#95;EXTRACTOR</code> | <code>""</code> | Rebuilt | enrich-source: metadata, classification, findings, notes |
| <code>histmersion.agents.roles.fixer</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ROLE&#95;FIXER</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.agents.roles.planner</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ROLE&#95;PLANNER</code> | <code>""</code> | Rebuilt | plan-goal (sub-goals, queries, works) and acquisition-sweep (ranking) |
| <code>histmersion.agents.roles.probe</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ROLE&#95;PROBE</code> | <code>""</code> | Rebuilt | &#96;histmersion agent probe&#96;: one tool call, one typed answer |
| <code>histmersion.agents.roles.reviewer</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ROLE&#95;REVIEWER</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.agents.roles.skeptic</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ROLE&#95;SKEPTIC</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.agents.roles.writer</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;ROLE&#95;WRITER</code> | <code>""</code> | Rebuilt | compile-article: drafts the article or the section to append |
| <code>histmersion.agents.run-documents.fractional-digits</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;RUN&#95;DOCUMENT&#95;FRACTIONAL&#95;DIGITS</code> | <code>16383</code> | Rebuilt | maximum fractional digits in durable run JSON; defaults to PostgreSQL's bound |
| <code>histmersion.agents.run-documents.integer-digits</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;RUN&#95;DOCUMENT&#95;INTEGER&#95;DIGITS</code> | <code>131072</code> | Rebuilt | maximum integer digits in durable run JSON; defaults to PostgreSQL's bound |
| <code>histmersion.agents.run-documents.max-bytes</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;RUN&#95;DOCUMENT&#95;MAX&#95;BYTES</code> | <code>1073741823</code> | Rebuilt | maximum encoded bytes of each durable run JSON document |
| <code>histmersion.agents.run-facet-values</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;RUN&#95;FACET&#95;VALUES</code> | <code>40</code> | Rebuilt | most values shown for each run-list facet |
| <code>histmersion.agents.run-tokens.grace-seconds</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;RUN&#95;TOKEN&#95;GRACE&#95;SECONDS</code> | <code>60</code> | Rebuilt | how long a token outlives its step's time limit, 1 to 3600 |
| <code>histmersion.agents.runtimes.claude-mod</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;CLAUDE&#95;MOD</code> | <code>true</code> | Rebuilt | the quota-guard mod in the headless Claude Code plugin |
| <code>histmersion.agents.runtimes.dir</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;RUNTIMES&#95;DIR</code> | <code>""</code> | Rebuilt | "" = &lt;data dir&gt;/agents (macOS ~/Library/Application Support/Histmersion/agents) |
| <code>histmersion.agents.runtimes.generate</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;GENERATE</code> | <code>true</code> | Rebuilt | write them when the server starts (only while agents.enabled) |
| <code>histmersion.agents.runtimes.interactive-mod</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;INTERACTIVE&#95;MOD</code> | <code>false</code> | Rebuilt | a reporting mod in the interactive plugin (your sessions report the plan's use) |
| <code>histmersion.agents.runtimes.opencode-schema</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;OPENCODE&#95;SCHEMA</code> | <code>"https://opencode.ai/config.json"</code> | Rebuilt | the $schema of the generated opencode configurations |
| <code>histmersion.agents.runtimes.plugin-author</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;PLUGIN&#95;AUTHOR</code> | <code>"Histmersion"</code> | Rebuilt | the author and marketplace owner the generated plugin manifests name |
| <code>histmersion.agents.runtimes.plugin-homepage</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;PLUGIN&#95;HOMEPAGE</code> | <code>"https://github.com/histmersion/histmersion"</code> | Rebuilt | the homepage the generated plugin manifests name |
| <code>histmersion.agents.scheduler.aging-hours</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;SCHEDULER&#95;AGING&#95;HOURS</code> | <code>24</code> | Rebuilt | an item gains one priority level per this many hours waited (0 = no aging) |
| <code>histmersion.agents.scheduler.currency-sources</code> | Number |  | <code>30</code> | Rebuilt | a goal's sources a currency check looks at |
| <code>histmersion.agents.scheduler.discover-per-query</code> | Number |  | <code>15</code> | Rebuilt | works an acquisition sweep asks per query |
| <code>histmersion.agents.scheduler.enabled</code> | Flag | <code>HISTMERSION&#95;AGENTS&#95;SCHEDULER</code> | <code>true</code> | Rebuilt | false: no manager's cron fires (the managers still run their items) |
| <code>histmersion.agents.scheduler.followups-per-source</code> | Number |  | <code>20</code> | Rebuilt | citing papers asked for per source |
| <code>histmersion.agents.scheduler.gathering-slots</code> | Number |  | <code>1</code> | Rebuilt | places kept for goals still gathering their sources |
| <code>histmersion.agents.scheduler.max-wait-hours</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;SCHEDULER&#95;MAX&#95;WAIT&#95;HOURS</code> | <code>72</code> | Rebuilt | an item that waited this long is admitted next (0 = no bound) |
| <code>histmersion.agents.scheduler.min-interval-minutes</code> | Number |  | <code>60</code> | Rebuilt | a cron may not fire more often than this |
| <code>histmersion.agents.scheduler.min-share</code> | Number |  | <code>0.05</code> | Rebuilt | every job type with work gets a start among the last ceil(1/min-share) starts (0 = none) |
| <code>histmersion.agents.scheduler.pool-overcommit</code> | Number |  | <code>2</code> | Rebuilt | runs one plan pool takes at once per call it serves (its max-calls-in-flight) |
| <code>histmersion.agents.scheduler.seed-every-hours</code> | Number |  | <code>24</code> | Rebuilt | a goal is swept at most this often |
| <code>histmersion.agents.scheduler.seed-goals-per-tick</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;SEED&#95;GOALS&#95;PER&#95;TICK</code> | <code>2</code> | Rebuilt | Seed before the plan: a goal with no source runs the deterministic candidate search (its queries, else its title; no model) and queues its legal open-access finds in its watcher's ingest backlog (drained within the day's ingest caps) before its plan is approved. Autopilot on, not draining. goals seeded per managers' tick (0 = off) |
| <code>histmersion.agents.scheduler.seed-ingest-per-goal</code> | Number |  | <code>5</code> | Rebuilt | legal open-access works queued per goal and sweep |
| <code>histmersion.agents.scheduler.share-window</code> | Number |  | <code>100</code> | Rebuilt | the recent starts the shares are counted over |
| <code>histmersion.agents.scheduler.strategy</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;SCHEDULER&#95;STRATEGY</code> | <code>"type-balanced"</code> | Rebuilt | THE CENTRAL SCHEDULER: one decision per managers' tick about which pending manager item starts a run, across every job type. Only a run that runs or is queued to run occupies a place (agents.max-concurrent-runs, a plan pool's calls); one waiting for a person's approval never does. &#96;histmersion agent scheduler&#96; shows the queue and why each item waits. type-balanced: the starts are spread over the job types by type-weights; inside a type the highest-priority goals first (then the oldest), so every goal advances. goal-first: the highest-priority goals, oldest first, take what they can use; newer goals of the same priority wait until the older ones have nothing to run. &#96;histmersion agent scheduler strategy &lt;name&gt;&#96; switches it live (kept in the database; &#96;default&#96; goes back to this value). |
| <code>histmersion.agents.scheduler.sweep-candidates</code> | Number |  | <code>30</code> | Rebuilt | candidates the ranking model sees per sweep |
| <code>histmersion.agents.scheduler.type-priorities</code> | Text |  | <code>"review=9, compile=8, extend=7, filter=6, propose=5, goal-plan=4, enrich=3, sweep=2, currency=1"</code> | Rebuilt | the job types' priorities: the order inside a goal (goal-first) and the tiebreak between types |
| <code>histmersion.agents.scheduler.type-weights</code> | Text | <code>HISTMERSION&#95;AGENTS&#95;SCHEDULER&#95;TYPE&#95;WEIGHTS</code> | <code>"review=3, compile=3, enrich=3, propose=2, goal-plan=2, sweep=2, extend=1, filter=1, currency=1"</code> | Rebuilt | type-balanced: each job type's share of the starts (types: goal-plan, propose, sweep, currency, enrich, compile, extend, filter, review; a type left out keeps its default; 0 = only through min-share and max-wait-hours) |
| <code>histmersion.agents.seed.max-articles</code> | Number |  | <code>6</code> | Rebuilt | articles per plan |
| <code>histmersion.agents.seed.max-overlap</code> | Number |  | <code>0.5</code> | Rebuilt | and shares less than this share (0..1) of them with any article of the area |
| <code>histmersion.agents.seed.min-sources</code> | Number |  | <code>5</code> | Rebuilt | a proposed article's filter returns at least this many sources |
| <code>histmersion.agents.seed.overlap-sources</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;SEED&#95;OVERLAP&#95;SOURCES</code> | <code>1000</code> | Rebuilt | sources of a filter an overlap is measured on |
| <code>histmersion.agents.seed.vocabulary</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;SEED&#95;VOCABULARY</code> | <code>40</code> | Rebuilt | most used topics and tags the planner is shown |
| <code>histmersion.agents.state.max-bytes</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;STATE&#95;MAX&#95;BYTES</code> | <code>1048576</code> | Rebuilt | largest scratch document in UTF-8 bytes, as sent and as stored |
| <code>histmersion.agents.state.number-digits</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;STATE&#95;NUMBER&#95;DIGITS</code> | <code>1000</code> | Rebuilt | most digits of one number written out in full, 1 to 16383 |
| <code>histmersion.agents.step.max-iterations</code> | Number |  | <code>6</code> | Rebuilt | tool-loop iterations of a probe (at most 3); a run's step uses its agent's max-turns |
| <code>histmersion.agents.step.max-retries</code> | Number |  | <code>2</code> | Rebuilt | re-asks after a typed answer fails code validation |
| <code>histmersion.agents.step.max-tokens</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;MAX&#95;TOKENS</code> | <code>4096</code> | Rebuilt | output tokens per LLM call |
| <code>histmersion.agents.step.previous-answer-chars</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;PREVIOUS&#95;ANSWER&#95;CHARS</code> | <code>60000</code> | Rebuilt | a re-asked step shows the model its rejected answer up to this many characters |
| <code>histmersion.agents.step.probe-answer-chars</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;PROBE&#95;ANSWER&#95;CHARS</code> | <code>2000</code> | Rebuilt | &#96;agent probe&#96;: how much of the model's raw answer is shown |
| <code>histmersion.agents.step.retry-points</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;RETRY&#95;POINTS</code> | <code>20</code> | Rebuilt | a re-asked step lists at most this many validation points to fix |
| <code>histmersion.agents.system-roles.autopilot.permissions</code> | Items | <code>HISTMERSION&#95;AGENTS&#95;SYSTEM&#95;ROLES&#95;AUTOPILOT</code> | <code>&#91;"research.write"&#93;</code> | Rebuilt | goal status advance, ensure and automatic decisions |
| <code>histmersion.agents.system-roles.housekeeping.permissions</code> | Items | <code>HISTMERSION&#95;AGENTS&#95;SYSTEM&#95;ROLES&#95;HOUSEKEEPING</code> | <code>&#91;"instance.read","data.backup","lint.fix"&#93;</code> | Rebuilt | the scheduled backup and the safe lint fixes |
| <code>histmersion.agents.system-roles.library-housework.permissions</code> | Items | <code>HISTMERSION&#95;AGENTS&#95;SYSTEM&#95;ROLES&#95;LIBRARY&#95;HOUSEWORK</code> | <code>&#91;"library.read","library.write","research.write","catalogue.read"&#93;</code> | Rebuilt | the enrich and watch managers' runs and the acquisition re-check |
| <code>histmersion.agents.system-roles.managers.permissions</code> | Items | <code>HISTMERSION&#95;AGENTS&#95;SYSTEM&#95;ROLES&#95;MANAGERS</code> | <code>&#91;"research.write","library.read"&#93;</code> | Rebuilt | the managers' supervisor: items, hints and events |
| <code>histmersion.agents.system-roles.research-kinds.permissions</code> | Items | <code>HISTMERSION&#95;AGENTS&#95;SYSTEM&#95;ROLES&#95;RESEARCH&#95;KINDS</code> | <code>&#91;"research.read","research.write","library.read","library.write"&#93;</code> | Rebuilt | the review and seed managers' runs |
| <code>histmersion.agents.tools.body-chars</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;TOOL&#95;BODY&#95;CHARS</code> | <code>4000</code> | Rebuilt | get&#95;source section=body without &#96;chars&#96; reads this much (never more than result-max-chars) |
| <code>histmersion.agents.tools.query-max-rows</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;TOOL&#95;QUERY&#95;MAX&#95;ROWS</code> | <code>50</code> | Rebuilt | rows of a &#96;query&#96; result an agent sees (agents.query.max-rows still bounds the query) |
| <code>histmersion.agents.tools.result-max-chars</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;TOOL&#95;RESULT&#95;MAX&#95;CHARS</code> | <code>8000</code> | Rebuilt | a longer result is cut at a line, with a trailer saying how to read on |
| <code>histmersion.agents.trace.keep-messages-days</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;KEEP&#95;MESSAGES&#95;DAYS</code> | <code>30</code> | Rebuilt | traced messages older than this are deleted (0 = keep all) |
| <code>histmersion.agents.trace.max-tool-result-chars</code> | Number |  | <code>4000</code> | Rebuilt | a tool result is truncated to this before it is stored |
| <code>histmersion.agents.trace.prune-every-minutes</code> | Number |  | <code>60</code> | Rebuilt | how often the pruning runs (at pool start, then after runs) |
| <code>histmersion.agents.verify.max-abs-year</code> | Number |  | <code>3000000</code> | Rebuilt | &#124;signed year&#124; a proposed period may carry (the Oldowan is ~2.6 Ma) |
| <code>histmersion.agents.verify.quote-min-ratio</code> | Number |  | <code>0.9</code> | Rebuilt | OCR-tolerant quote match: share of the quote found verbatim (normalised) |
| <code>histmersion.agents.watchdog.heartbeat-seconds</code> | Number |  | <code>30</code> | Rebuilt | how often the last sign of life is written to jobs.heartbeat&#95;at |
| <code>histmersion.agents.watchdog.interrupted-resume-minutes</code> | Number |  | <code>1</code> | Rebuilt | a run nobody watches (schedule, ingest, manager) that a restart interrupted goes on after this |
| <code>histmersion.agents.watchdog.max-stalls</code> | Number |  | <code>3</code> | Rebuilt | the stall on one step that fails the run |
| <code>histmersion.agents.watchdog.resume-minutes</code> | Number |  | <code>10</code> | Rebuilt | a stalled run is re-queued this long after the stall |
| <code>histmersion.agents.watchdog.stall-grace-minutes</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;STALL&#95;GRACE&#95;MINUTES</code> | <code>5</code> | Rebuilt | the automatic stall threshold's margin over the rounded-up longest provider timeout |
| <code>histmersion.agents.watchdog.stall-minutes</code> | Number | <code>HISTMERSION&#95;AGENTS&#95;STALL&#95;MINUTES</code> | <code>0</code> | Rebuilt | 0 = the longest provider timeout + 5 minutes |
| <code>histmersion.auth.api-key</code> | Text | <code>HISTMERSION&#95;API&#95;KEY</code> | credential: FromEnvironment | Rebuilt | The owner's API key: every request that may do more than the public operations sends it as &#96;Authorization: Bearer &lt;key&gt;&#96; (the CLI, the MCP clients), or opens a browser session with it once. It is required from every network, the loopback included: no network makes a request the owner's. Empty (the default): the server keeps the key in &#96;owner.key&#96; beside the user config file (readable by you alone), drawing a new one on its first start. A change takes effect at the next start and ends every session. |
| <code>histmersion.auth.authenticated-networks</code> | Items |  | <code>&#91;&#93;</code> | SetOnce(Access) | requests from these need api-key, e.g. &#91;"0.0.0.0/0", "::/0"&#93; |
| <code>histmersion.auth.hosts</code> | Items |  | <code>&#91;&#93;</code> | SetOnce(Access) | more names a request may give in its Host header |
| <code>histmersion.auth.origins</code> | Items |  | <code>&#91;&#93;</code> | SetOnce(Access) | more page origins that may send changes (https://name&#91;:port&#93;) |
| <code>histmersion.auth.proxy-networks</code> | Items |  | <code>&#91;&#93;</code> | SetOnce(Access) | The networks a reverse proxy connects from: &#91;"127.0.0.0/8", "::1/128"&#93; for one on this machine (tailscale serve, Caddy, nginx), a load balancer's address or network for one elsewhere; empty, no proxy. A request that carries Forwarded, X-Forwarded-For, X-Forwarded-Host, X-Forwarded-Proto, X-Real-IP or Via came through a proxy. From a peer in no proxy network it is refused (403) whatever it carries. From a peer in one, the client address the proxy reports decides, judged against the three lists above exactly as a direct connection from it would be: it is read from Forwarded's for=, else X-Forwarded-For, else X-Real-IP, walking the chain from the right past every address in these networks (a chain of proxies only: its leftmost). Every one of those headers present must parse and name that client or a proxy; a report that is missing, unknown, obfuscated, malformed, longer than 16 hops or contradictory needs api-key. A proxy network lets nothing in by itself: its peers must also be in trusted- or authenticated-networks. Required to cover loopback when public-url is https and loopback is trusted. |
| <code>histmersion.auth.refused-networks</code> | Items |  | <code>&#91;&#93;</code> | SetOnce(Access) | Requests from these are refused (403), whatever they carry. Bound to 0.0.0.0 with no key, list everything the trusted networks leave out: refused-networks = &#91;"0.0.0.0/0", "::/0"&#93; |
| <code>histmersion.auth.session-hours</code> | Number | <code>HISTMERSION&#95;AUTH&#95;SESSION&#95;HOURS</code> | <code>168</code> | Rebuilt | how long a browser session opened with the key lasts |
| <code>histmersion.auth.trusted-as</code> | Text |  | <code>"owner"</code> | SetOnce(Access) | the role the API key holds; "owner" is the one key so far |
| <code>histmersion.auth.trusted-networks</code> | Items |  | <code>&#91;"127.0.0.0/8","::1/128"&#93;</code> | SetOnce(Access) | Requests from these are let in without the key as no one: they may do what the &#96;anonymous&#96; role holds (the public operations) and nothing else. With a tailnet (Tailscale), every device on it as well: trusted-networks = &#91;"127.0.0.0/8", "::1/128", "100.64.0.0/10", "fd7a:115c:a1e0::/48"&#93; |
| <code>histmersion.backups.dir</code> | Text | <code>HISTMERSION&#95;BACKUPS&#95;DIR</code> | <code>"backups"</code> | Rebuilt | SERVER-side directory for pg&#95;dump archives (the bundle: &lt;data-dir&gt;/backups) |
| <code>histmersion.backups.keep</code> | Number | <code>HISTMERSION&#95;BACKUPS&#95;KEEP</code> | <code>5</code> | Rebuilt | archives left after a dump (the newest; older ones are deleted); 0 keeps every one. Each is a full dump — they add up fast |
| <code>histmersion.backups.pg-bin-dir</code> | Text | <code>HISTMERSION&#95;PG&#95;BIN&#95;DIR</code> | <code>""</code> | Rebuilt | where pg&#95;dump/pg&#95;restore live when they are not on PATH macOS/homebrew: /opt/homebrew/opt/libpq/bin (libpq is keg-only) |
| <code>histmersion.backups.request-wait-seconds</code> | Number | <code>HISTMERSION&#95;BACKUP&#95;REQUEST&#95;WAIT</code> | <code>25</code> | Rebuilt | POST /api/backup waits this long, then answers &#96;running&#96; (the dump goes on as a job; well under any 60 s proxy/idle cut) |
| <code>histmersion.backups.restore-drain-seconds</code> | Number | <code>HISTMERSION&#95;RESTORE&#95;DRAIN&#95;SECONDS</code> | <code>60</code> | Rebuilt | a restore first waits this long for the writes, connections and workers in flight; a write or connection still out then: it changes nothing |
| <code>histmersion.backups.restore-jobs</code> | Number | <code>HISTMERSION&#95;RESTORE&#95;JOBS</code> | <code>4</code> | Rebuilt | parallel pg&#95;restore jobs loading the scratch database |
| <code>histmersion.backups.restore-timeout-seconds</code> | Number | <code>HISTMERSION&#95;RESTORE&#95;TIMEOUT&#95;SECONDS</code> | <code>14400</code> | Rebuilt | a restore loads into a scratch database first; one that outlives this is stopped and the live database stays as it was |
| <code>histmersion.backups.timeout-seconds</code> | Number |  | <code>1800</code> | Rebuilt | a dump that outlives this is killed rather than hanging a request (a restore has its own restore-timeout-seconds) |
| <code>histmersion.basemap.bathymetry.attribution</code> | Text |  | <code>"sea floor: &lt;a href=&#92;"https://www.ncei.noaa.gov/products/etopo-global-relief-model&#92;"&gt;ETOPO1&lt;/a&gt; (NOAA, public domain) via &lt;a href=&#92;"https://registry.opendata.aws/terrain-tiles/&#92;"&gt;Mapzen Terrain Tiles&lt;/a&gt;"</code> | Rebuilt |  |
| <code>histmersion.basemap.bathymetry.estimated-tile-bytes</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;BATHYMETRY&#95;ESTIMATED&#95;TILE&#95;BYTES</code> | <code>81920</code> | Rebuilt | planning estimate per PNG tile, used before downloading |
| <code>histmersion.basemap.bathymetry.gebco.attribution</code> | Text |  | <code>"sea floor: &lt;a href=&#92;"https://www.gebco.net/data-products/gridded-bathymetry-data&#92;"&gt;GEBCO&#95;2026 Grid&lt;/a&gt;, GEBCO Bathymetric Compilation Group 2026, &lt;a href=&#92;"https://doi.org/10.5285/4f68d5c7-45eb-f999-e063-7086abc036fa&#92;"&gt;doi:10.5285/4f68d5c7-45eb-f999-e063-7086abc036fa&lt;/a&gt; (public domain)"</code> | Rebuilt | the citation GEBCO asks for (the grid is in the public domain; use accepts its terms and disclaimer) |
| <code>histmersion.basemap.bathymetry.gebco.header-bytes</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;GEBCO&#95;HEADER&#95;BYTES</code> | <code>262144</code> | Rebuilt | initial bounded GeoTIFF header request |
| <code>histmersion.basemap.bathymetry.gebco.max-grids</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;GEBCO&#95;MAX&#95;GRIDS</code> | <code>8</code> | Rebuilt | maximum intersecting GEBCO grids retained while planning |
| <code>histmersion.basemap.bathymetry.gebco.max-rows</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;GEBCO&#95;MAX&#95;ROWS</code> | <code>65536</code> | Rebuilt | maximum GeoTIFF rows indexed from one grid |
| <code>histmersion.basemap.bathymetry.gebco.max-zoom</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;GEBCO&#95;MAX&#95;ZOOM</code> | <code>8</code> | Rebuilt | a 256-pixel tile of zoom 8 is ~450 m a pixel at 40°: the grid's own spacing |
| <code>histmersion.basemap.bathymetry.gebco.row-cache-mb</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;GEBCO&#95;ROW&#95;CACHE&#95;MB</code> | <code>64</code> | Rebuilt | maximum staged GEBCO row data retained in memory, in MiB |
| <code>histmersion.basemap.bathymetry.gebco.tile-degrees</code> | Number |  | <code>90</code> | Rebuilt | the grid's GeoTIFFs are 90° squares |
| <code>histmersion.basemap.bathymetry.gebco.url</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;GEBCO&#95;URL</code> | <code>"https://dap.ceda.ac.uk/bodc/gebco/global/gebco&#95;2026/ice&#95;surface&#95;elevation/geotiff/gebco&#95;2026&#95;n{north}&#95;s{south}&#95;w{west}&#95;e{east}&#95;geotiff.tif"</code> | Rebuilt |  |
| <code>histmersion.basemap.bathymetry.max-tiles</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;BATHYMETRY&#95;MAX&#95;TILES</code> | <code>262144</code> | Rebuilt | maximum generated sea-floor tiles before publication |
| <code>histmersion.basemap.bathymetry.max-zoom</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;BATHYMETRY&#95;MAX&#95;ZOOM</code> | <code>7</code> | Rebuilt | ETOPO1 is 1 arc-minute (~1.8 km): deeper zooms only repeat it |
| <code>histmersion.basemap.bathymetry.on-demand.cache-gb</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;BATHYMETRY&#95;CACHE&#95;GB</code> | <code>0.5</code> | Rebuilt |  |
| <code>histmersion.basemap.bathymetry.on-demand.concurrency</code> | Number |  | <code>2</code> | Rebuilt |  |
| <code>histmersion.basemap.bathymetry.on-demand.enabled</code> | Flag | <code>HISTMERSION&#95;BASEMAP&#95;BATHYMETRY&#95;ON&#95;DEMAND</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.basemap.bathymetry.on-demand.max-zoom</code> | Number |  | <code>7</code> | Rebuilt | as the download: ETOPO1 has no more detail deeper |
| <code>histmersion.basemap.bathymetry.on-demand.requests-per-second</code> | Number |  | <code>8</code> | Rebuilt |  |
| <code>histmersion.basemap.bathymetry.on-demand.retry-after-seconds</code> | Number |  | <code>30</code> | Rebuilt |  |
| <code>histmersion.basemap.bathymetry.request-gap-ms</code> | Number |  | <code>100</code> | Rebuilt |  |
| <code>histmersion.basemap.bathymetry.source</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;BATHYMETRY&#95;SOURCE</code> | <code>"etopo1"</code> | Rebuilt | what &#96;fetch --layer bathymetry&#96; makes the extract from: etopo1 (the tiles above) or gebco — the GEBCO grid, 15 arc-seconds (~460 m, four times sharper than ETOPO1), public domain. GEBCO publishes it as eight 90° GeoTIFFs of uncompressed rows (890 MB each): the fetch reads only the rows the region needs, by range, and makes the tiles itself (-12,20,90,62: about 0.9 GB read, ~0.35 GB kept; the world reads all eight). Outside the region, and on demand, the sea floor stays ETOPO1's. |
| <code>histmersion.basemap.bathymetry.url</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;BATHYMETRY&#95;URL</code> | <code>"https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"</code> | Rebuilt | whose sea is ETOPO1's depth (NOAA, public domain) — the relief's own tiles have the sea flat at 0. One GET a tile; zooms 0…max-zoom of &#96;bbox&#96; (7: 21 845 tiles, ~1.8 GB for the world; ~1 200, ~100 MB for -12,20,90,62). |
| <code>histmersion.basemap.bbox</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;BBOX</code> | <code>"world"</code> | Rebuilt | what a fetch downloads: "world", or minLon,minLat,maxLon,maxLat for a smaller install ("-12,20,90,62", Atlantic Europe to the Indus, was the default until 2026-10-27: ~2 GB against the world's ~8.8 GB) |
| <code>histmersion.basemap.dir</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;DIR</code> | <code>""</code> | Rebuilt | "" = $XDG&#95;CACHE&#95;HOME/histmersion/basemap, else ~/.cache/histmersion/basemap |
| <code>histmersion.basemap.fetch-hosts</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;FETCH&#95;HOSTS</code> | <code>"build.protomaps.com,build-metadata.protomaps.dev,download.mapterhorn.com,raw.githubusercontent.com,s3.amazonaws.com,dap.ceda.ac.uk"</code> | Rebuilt | the hosts a fetch may reach through the host policy, comma-separated (checked again after each redirect) |
| <code>histmersion.basemap.labels.attribution</code> | Text |  | <code>"names: &lt;a href=&#92;"https://www.naturalearthdata.com&#92;"&gt;Natural Earth&lt;/a&gt; (public domain)"</code> | Rebuilt |  |
| <code>histmersion.basemap.labels.estimated-bytes</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;LABELS&#95;ESTIMATED&#95;BYTES</code> | <code>1400000</code> | Rebuilt | planning estimate for a label archive; dry runs do not contact Natural Earth |
| <code>histmersion.basemap.labels.files</code> | Items |  | <code>&#91;"ne&#95;10m&#95;geography&#95;regions&#95;polys","ne&#95;10m&#95;geography&#95;regions&#95;points","ne&#95;10m&#95;geography&#95;regions&#95;elevation&#95;points","ne&#95;10m&#95;lakes","ne&#95;10m&#95;rivers&#95;lake&#95;centerlines"&#93;</code> | Rebuilt |  |
| <code>histmersion.basemap.labels.language</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;LANGUAGE</code> | <code>"en"</code> | Rebuilt | the names shown unless a style says otherwise: en, local (each in its own language), or a code the data carries (de, fr, el, tr, ar, ru, zh-Hans, …) |
| <code>histmersion.basemap.labels.max-features</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;LABELS&#95;MAX&#95;FEATURES</code> | <code>100000</code> | Rebuilt | maximum raw features accepted from one Natural Earth file |
| <code>histmersion.basemap.labels.max-generated-mb</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;LABELS&#95;MAX&#95;GENERATED&#95;MB</code> | <code>64</code> | Rebuilt | maximum compressed label-tile data, in MiB |
| <code>histmersion.basemap.labels.max-tiles</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;LABELS&#95;MAX&#95;TILES</code> | <code>262144</code> | Rebuilt | maximum generated physical-name tiles before publication |
| <code>histmersion.basemap.labels.max-zoom</code> | Number |  | <code>8</code> | Rebuilt | the names are kept to this zoom and drawn from it deeper |
| <code>histmersion.basemap.labels.url</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;LABELS&#95;URL</code> | <code>"https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/{file}.geojson"</code> | Rebuilt | ranges, deserts, peninsulas, plateaus, lakes, major rivers, peaks and capes from Natural Earth's label layers (public domain), cut to &#96;bbox&#96; and stored as labels.pmtiles (about 1.4 MB). No settlements, countries or roads. &#96;histmersion basemap fetch --layer labels&#96; adds them to an existing download. |
| <code>histmersion.basemap.map-max-zoom</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;MAP&#95;MAX&#95;ZOOM</code> | <code>16</code> | Rebuilt | how far the map zooms in on Readable and Physical (the online maps keep ui.tiles-max-zoom) |
| <code>histmersion.basemap.max-request-mb</code> | Number |  | <code>64</code> | Rebuilt | the largest single range request |
| <code>histmersion.basemap.min-free-gb</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;MIN&#95;FREE&#95;GB</code> | <code>5</code> | Rebuilt | a fetch is refused when it would leave less free disk than this |
| <code>histmersion.basemap.overfetch</code> | Number |  | <code>0.05</code> | Rebuilt | a gap up to this share of a request is read rather than split into two requests |
| <code>histmersion.basemap.request-gap-ms</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;REQUEST&#95;GAP&#95;MS</code> | <code>250</code> | Rebuilt | the pause between two range requests to a provider |
| <code>histmersion.basemap.retries</code> | Number |  | <code>4</code> | Rebuilt | a slow-down answer (429, 502–504) or a dropped connection, asked again |
| <code>histmersion.basemap.sampling.ancestor-levels</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;SAMPLING&#95;ANCESTOR&#95;LEVELS</code> | <code>6</code> | Rebuilt | the largest zoom difference for a missing terrain tile; zero disables fallback |
| <code>histmersion.basemap.sampling.decoded-cache-entries</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;SAMPLING&#95;DECODED&#95;CACHE&#95;ENTRIES</code> | <code>8</code> | Rebuilt | decoded terrain images retained in memory; zero disables this cache |
| <code>histmersion.basemap.sampling.max-pixels</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;SAMPLING&#95;MAX&#95;PIXELS</code> | <code>1048576</code> | Rebuilt | the largest decoded terrain tile, in pixels |
| <code>histmersion.basemap.sampling.rendered-cache-entries</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;SAMPLING&#95;RENDERED&#95;CACHE&#95;ENTRIES</code> | <code>96</code> | Rebuilt | resampled terrain tiles retained in memory; zero disables this cache |
| <code>histmersion.basemap.setup-areas</code> | Items |  | <code>&#91;"The whole world&#124;world&#124;8.8","Europe, the Mediterranean and the Near East&#124;-12,20,90,62&#124;2.0"&#93;</code> | Rebuilt | the areas the first-run setup and Settings offer to download: "&lt;what it is&gt;&#124;&lt;world, or minLon,minLat,maxLon,maxLat&gt;&#124;&lt;about how many GB its download is&gt;" |
| <code>histmersion.basemap.terrain.attribution</code> | Text |  | <code>"terrain © &lt;a href=&#92;"https://mapterhorn.com/attribution&#92;"&gt;Mapterhorn&lt;/a&gt; (Copernicus DEM © DLR e.V., Airbus DS, EU/ESA, and others)"</code> | Rebuilt |  |
| <code>histmersion.basemap.terrain.focus-regions</code> | Items |  | <code>&#91;"aegean 21.5,35,28.5,41.5","anatolia 26,36,45,42.5","levant 33.5,29.5,37.5,37.5","mesopotamia 38,29,49,38","nile-delta 29,30,32.5,31.7","argolid 22.5,37.4,23.2,37.9"&#93;</code> | Rebuilt | named regions for &#96;histmersion basemap fetch --layer terrain --focus &lt;name&gt;&#96;: their relief to on-demand.max-zoom kept for good (&#96;terrain-focus/&lt;name&gt;.pmtiles&#96;, never evicted) — "name minLon,minLat,maxLon,maxLat" |
| <code>histmersion.basemap.terrain.max-zoom</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;TERRAIN&#95;MAX&#95;ZOOM</code> | <code>8</code> | Rebuilt | 512-pixel tiles: as sharp as 256-pixel tiles one zoom deeper |
| <code>histmersion.basemap.terrain.on-demand.cache-gb</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;TERRAIN&#95;CACHE&#95;GB</code> | <code>3</code> | Rebuilt | the cache's ceiling (about 100 KB a tile: ~30 000 tiles) |
| <code>histmersion.basemap.terrain.on-demand.concurrency</code> | Number |  | <code>2</code> | Rebuilt | range requests at once |
| <code>histmersion.basemap.terrain.on-demand.enabled</code> | Flag | <code>HISTMERSION&#95;BASEMAP&#95;TERRAIN&#95;ON&#95;DEMAND</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.basemap.terrain.on-demand.max-zoom</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;TERRAIN&#95;ON&#95;DEMAND&#95;MAX&#95;ZOOM</code> | <code>12</code> | Rebuilt | Mapterhorn's planet file goes to 12 |
| <code>histmersion.basemap.terrain.on-demand.requests-per-second</code> | Number |  | <code>8</code> | Rebuilt | at most this many requests begin each second |
| <code>histmersion.basemap.terrain.on-demand.retry-after-seconds</code> | Number |  | <code>30</code> | Rebuilt | after a failed request (offline): none for this long, the page gets no tile |
| <code>histmersion.basemap.terrain.url</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;TERRAIN&#95;URL</code> | <code>"https://download.mapterhorn.com/planet.pmtiles"</code> | Rebuilt |  |
| <code>histmersion.basemap.tile-cache-seconds</code> | Number |  | <code>86400</code> | Rebuilt | Cache-Control of a served tile (its URL changes with each fetch) |
| <code>histmersion.basemap.timeout-seconds</code> | Number |  | <code>900</code> | Rebuilt | one range request |
| <code>histmersion.basemap.vector.attribution</code> | Text |  | <code>"© &lt;a href=&#92;"https://www.openstreetmap.org/copyright&#92;"&gt;OpenStreetMap&lt;/a&gt; (ODbL), &lt;a href=&#92;"https://www.naturalearthdata.com&#92;"&gt;Natural Earth&lt;/a&gt;, &lt;a href=&#92;"https://protomaps.com&#92;"&gt;Protomaps&lt;/a&gt;"</code> | Rebuilt |  |
| <code>histmersion.basemap.vector.build</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;BUILD</code> | <code>"latest"</code> | Rebuilt | "latest", or a build key to pin one |
| <code>histmersion.basemap.vector.builds-url</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;BUILDS&#95;URL</code> | <code>"https://build-metadata.protomaps.dev/builds.json"</code> | Rebuilt |  |
| <code>histmersion.basemap.vector.drop</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;DROP</code> | <code>"roads; transit; buildings; boundaries; places; pois +peak +volcano +saddle +mountain&#95;pass +cave&#95;entrance +spring +hot&#95;spring +geyser +waterfall +cliff +glacier"</code> | Rebuilt | what is NEVER stored ("; " between layers): a layer alone is dropped whole, "kind" drops that kind, "+kind" spares it and drops the rest of the layer. Everything else — earth, water (with every name:&#42;), landcover, landuse, natural points, layers a newer build adds — is kept, and the terrain style decides what is drawn, so restyling never needs a new download. "" keeps everything; &#96;histmersion basemap fetch --keep-all&#96; does so once. |
| <code>histmersion.basemap.vector.max-zoom</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;MAX&#95;ZOOM</code> | <code>10</code> | Rebuilt |  |
| <code>histmersion.basemap.vector.on-demand.cache-gb</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;VECTOR&#95;CACHE&#95;GB</code> | <code>2</code> | Rebuilt | the cache's ceiling (a thinned tile is ~5–60 KB) |
| <code>histmersion.basemap.vector.on-demand.concurrency</code> | Number |  | <code>2</code> | Rebuilt |  |
| <code>histmersion.basemap.vector.on-demand.enabled</code> | Flag | <code>HISTMERSION&#95;BASEMAP&#95;VECTOR&#95;ON&#95;DEMAND</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.basemap.vector.on-demand.max-zoom</code> | Number | <code>HISTMERSION&#95;BASEMAP&#95;VECTOR&#95;ON&#95;DEMAND&#95;MAX&#95;ZOOM</code> | <code>12</code> | Rebuilt | the planet goes to 15; deeper, the map enlarges zoom 12's tiles |
| <code>histmersion.basemap.vector.on-demand.requests-per-second</code> | Number |  | <code>8</code> | Rebuilt |  |
| <code>histmersion.basemap.vector.on-demand.retry-after-seconds</code> | Number |  | <code>30</code> | Rebuilt |  |
| <code>histmersion.basemap.vector.url</code> | Text | <code>HISTMERSION&#95;BASEMAP&#95;VECTOR&#95;URL</code> | <code>"https://build.protomaps.com/{build}"</code> | Rebuilt | {build} = a key of builds-url ("20261019.pmtiles") |
| <code>histmersion.bundles.chunk-bytes</code> | Number | <code>HISTMERSION&#95;BUNDLES&#95;CHUNK&#95;BYTES</code> | <code>65536</code> | Rebuilt | bytes per archive and blob stream chunk |
| <code>histmersion.bundles.dir</code> | Text | <code>HISTMERSION&#95;BUNDLES&#95;DIR</code> | <code>"bundles"</code> | Rebuilt | SERVER-side scratch for &#96;bundle export&#96; (built here, then downloaded) and for an uploaded bundle while &#96;verify&#96;/&#96;import&#96; read it |
| <code>histmersion.bundles.manifest-bytes</code> | Number | <code>HISTMERSION&#95;BUNDLES&#95;MANIFEST&#95;BYTES</code> | <code>1048576</code> | Rebuilt | maximum bytes in the bundle manifest |
| <code>histmersion.bundles.max-bytes</code> | Number | <code>HISTMERSION&#95;BUNDLES&#95;MAX&#95;BYTES</code> | <code>17179869184</code> | Rebuilt | maximum uploaded archive size in bytes |
| <code>histmersion.bundles.page-size</code> | Number | <code>HISTMERSION&#95;BUNDLES&#95;PAGE&#95;SIZE</code> | <code>256</code> | Rebuilt | owner records read per bounded export page |
| <code>histmersion.bundles.record-bytes</code> | Number | <code>HISTMERSION&#95;BUNDLES&#95;RECORD&#95;BYTES</code> | <code>16777216</code> | Rebuilt | maximum bytes in one carried NDJSON record |
| <code>histmersion.bundles.stale-minutes</code> | Number | <code>HISTMERSION&#95;BUNDLES&#95;STALE&#95;MINUTES</code> | <code>60</code> | Rebuilt | a finished export older than this is deleted by the next export |
| <code>histmersion.cli.agent.definition</code> | Text | <code>HISTMERSION&#95;AGENT&#95;DEFINITION</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.cli.agent.model</code> | Text | <code>HISTMERSION&#95;AGENT&#95;MODEL</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.cli.agent.plugin</code> | Text | <code>HISTMERSION&#95;AGENT&#95;PLUGIN</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.cli.agent.provider</code> | Text | <code>HISTMERSION&#95;AGENT&#95;PROVIDER</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.cli.agent.workflow</code> | Text | <code>HISTMERSION&#95;AGENT&#95;WORKFLOW</code> | <code>""</code> | Rebuilt |  |
| <code>histmersion.cli.calibre.calibredb</code> | Text | <code>HISTMERSION&#95;CALIBRE&#95;CALIBREDB</code> | <code>"calibredb"</code> | Rebuilt | absolute path if it is not on PATH |
| <code>histmersion.cli.calibre.library-dir</code> | Text | <code>HISTMERSION&#95;CALIBRE&#95;LIBRARY&#95;DIR</code> | <code>"~/Calibre Library"</code> | Rebuilt |  |
| <code>histmersion.cli.calibre.originals-dir</code> | Text | <code>HISTMERSION&#95;CALIBRE&#95;ORIGINALS&#95;DIR</code> | <code>""</code> | Rebuilt | optional: host dir of originals as &lt;citekey&gt;/paper.&#42;; &#96;calibre push&#96;/&#96;sync&#96; else download the server's stored original |
| <code>histmersion.cli.calibre.sqlite</code> | Text | <code>HISTMERSION&#95;CALIBRE&#95;SQLITE3</code> | <code>"sqlite3"</code> | Rebuilt | read-only fallback while the Calibre GUI holds the DB |
| <code>histmersion.cli.follow-backoff-seconds</code> | Number | <code>HISTMERSION&#95;FOLLOW&#95;BACKOFF&#95;SECONDS</code> | <code>30</code> | Rebuilt | After a status check that failed for a moment, the wait before the next one doubles from the poll interval up to this many seconds. |
| <code>histmersion.cli.follow-failed-polls</code> | Number | <code>HISTMERSION&#95;FOLLOW&#95;FAILED&#95;POLLS</code> | <code>5</code> | Rebuilt | How many status checks may fail in a row before a command stops following; it then exits 8 (outcome unknown) and the job goes on on the server. |
| <code>histmersion.cli.follow-poll-millis</code> | Number | <code>HISTMERSION&#95;FOLLOW&#95;POLL&#95;MILLIS</code> | <code>1000</code> | Rebuilt | How often a command that follows a job asks the server how it stands, in milliseconds. |
| <code>histmersion.cli.follow-timeout-seconds</code> | Number | <code>HISTMERSION&#95;FOLLOW&#95;TIMEOUT</code> | <code>21600</code> | Rebuilt | How long a command waits for the job or backup it started (an ingest, &#96;backup&#96;, &#96;vacuum&#96;), in seconds; past it, it exits 8 (outcome unknown) and the work goes on on the server. |
| <code>histmersion.cli.plugins.command-grace-millis</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;COMMAND&#95;GRACE&#95;MILLIS</code> | <code>2000</code> | Rebuilt | how long a plugin command that overran may take to stop |
| <code>histmersion.cli.plugins.command-minutes</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;COMMAND&#95;MINUTES</code> | <code>60</code> | Rebuilt | bounds one plugin command: a relink, a description, a download |
| <code>histmersion.cli.plugins.command-output-bytes</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;COMMAND&#95;OUTPUT&#95;BYTES</code> | <code>16777216</code> | Rebuilt | the most output one plugin command may print |
| <code>histmersion.cli.plugins.curl</code> | Text | <code>HISTMERSION&#95;CURL</code> | <code>"curl"</code> | Rebuilt | downloads a plugin (&#96;plugin add &lt;url&gt;&#96;, Maven); absolute path if not on PATH |
| <code>histmersion.cli.plugins.install-dir</code> | Text | <code>HISTMERSION&#95;INSTALL&#95;DIR</code> | <code>""</code> | Rebuilt | "" = the install this CLI belongs to (above its bin/), else ~/Applications/Histmersion (macOS) or ~/.local/opt/histmersion |
| <code>histmersion.cli.plugins.maven-repos</code> | Text | <code>HISTMERSION&#95;PLUGIN&#95;MAVEN&#95;REPOS</code> | <code>"https://repo1.maven.org/maven2"</code> | Rebuilt | comma-separated, tried in order (group:artifact:version) |
| <code>histmersion.cli.server-url</code> | Text | <code>HISTMERSION&#95;SERVER&#95;URL</code> | <code>"http://localhost:8000"</code> | Rebuilt |  |
| <code>histmersion.cli.token-file</code> | Text | <code>HISTMERSION&#95;TOKEN&#95;FILE</code> | <code>""</code> | Rebuilt | The API key the CLI sends to a server that needs it: $HISTMERSION&#95;TOKEN, else the first line of this file (keep it readable by you alone). Never on the command line, where &#96;ps&#96; shows it. |
| <code>histmersion.config.drain-seconds</code> | Number | <code>HISTMERSION&#95;CONFIG&#95;DRAIN&#95;SECONDS</code> | <code>10</code> | Rebuilt | how long a reload waits for the previous generation's users (in-flight requests, job steps) before it reports them |
| <code>histmersion.config.watch</code> | Flag | <code>HISTMERSION&#95;CONFIG&#95;WATCH</code> | <code>false</code> | Rebuilt | &#96;histmersion config reload&#96; (POST /api/config/reload, the MCP &#96;config&#96; tool) reads the config file again and switches the running server to it: changed components (the database pool, the migrations of a new database, the plugins whose block changed, the acquisition clients) are built beside the running ones and swapped in only when all of them built. Restart-only, kept at the running value and listed in the report: server.host, server.port, server.request-timeout-seconds, server.shutdown-grace-seconds, runtime.&#42;, agents.enabled, agents.max-concurrent-runs, agents.max-llm-calls-in-flight, converter.parallelism, auth.trusted-networks, auth.authenticated-networks, auth.refused-networks, auth.proxy-networks, auth.trusted-as, auth.hosts, auth.origins, log.queue-size. reload by itself when the config file changes |
| <code>histmersion.config.watch-debounce-ms</code> | Number | <code>HISTMERSION&#95;CONFIG&#95;WATCH&#95;DEBOUNCE&#95;MS</code> | <code>500</code> | Rebuilt | …this long after its last change (an editor writes in steps) |
| <code>histmersion.converter.dpi</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;DPI</code> | <code>150</code> | Rebuilt | rasterisation dpi for extracted figures |
| <code>histmersion.converter.health-cache-ms</code> | Number |  | <code>30000</code> | Rebuilt | …and the probe's answer is reused for this long |
| <code>histmersion.converter.health-timeout-ms</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;HEALTH&#95;TIMEOUT&#95;MS</code> | <code>2000</code> | Rebuilt | /api/health must answer promptly whatever the sidecar is doing; past this it reads "degraded" |
| <code>histmersion.converter.max-image-px</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;MAX&#95;IMAGE&#95;PX</code> | <code>2000</code> | Rebuilt | longest side of a stored figure; larger ones are downscaled |
| <code>histmersion.converter.parallelism</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;PARALLELISM</code> | <code>1</code> | SetOnce(OcrPool) | bounded OCR worker pool; docling is CPU-bound |
| <code>histmersion.converter.seconds-per-page</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;SECONDS&#95;PER&#95;PAGE</code> | <code>2</code> | Rebuilt | fast path (pymupdf4llm) — generous: this guards a hang |
| <code>histmersion.converter.seconds-per-page-quality</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;SECONDS&#95;PER&#95;PAGE&#95;QUALITY</code> | <code>8</code> | Rebuilt | quality path (docling layout + OCR) |
| <code>histmersion.converter.seconds-per-scanned-page</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;SECONDS&#95;PER&#95;SCANNED&#95;PAGE</code> | <code>15</code> | Rebuilt | a page without a text layer is OCR'd even on the fast path |
| <code>histmersion.converter.spool-dir</code> | Text | <code>HISTMERSION&#95;SPOOL&#95;DIR</code> | <code>"/var/tmp/histmersion-uploads"</code> | Rebuilt | server-side copy of an upload, so &#96;reocr&#96; needs no re-upload |
| <code>histmersion.converter.timeout-seconds</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;TIMEOUT</code> | <code>600</code> | Rebuilt | the least a conversion is given; a long document gets pages × seconds-per-page when that is more |
| <code>histmersion.converter.url</code> | Text | <code>HISTMERSION&#95;CONVERTER&#95;URL</code> | <code>"http://localhost:8100"</code> | Rebuilt |  |
| <code>histmersion.corpus.dir</code> | Text | <code>HISTMERSION&#95;CORPUS&#95;DIR</code> | <code>""</code> | Rebuilt | server-side path of wiki/sources for &#96;seed&#96; with no argument |
| <code>histmersion.data.credits</code> | Items | <code>HISTMERSION&#95;DATA&#95;CREDITS</code> | <code>&#91;{"credit":"© OpenStreetMap contributors","licence":"ODbL 1.0","licence-url":"https://opendatacommons.org/licenses/odbl/1-0/","name":"OpenStreetMap","on-map":true,"url":"https://www.openstreetmap.org/copyright","used-for":"the base map (online tiles, and the Readable and Physical styles through Protomaps)"},{"credit":"Protomaps","licence":"BSD (code), ODbL (data)","licence-url":"https://opendatacommons.org/licenses/odbl/1-0/","name":"Protomaps basemap","on-map":true,"url":"https://protomaps.com","used-for":"the Readable and Physical styles; the extract kept here is an ODbL derivative of OpenStreetMap, filtered by basemap.vector.drop"},{"credit":"© ESA WorldCover project 2020 / Contains modified Copernicus Sentinel data (2020) processed by ESA WorldCover consortium","licence":"CC BY 4.0","licence-url":"https://creativecommons.org/licenses/by/4.0/","name":"ESA WorldCover (via Daylight landcover)","on-map":true,"url":"https://esa-worldcover.org/en/data-access","used-for":"the land cover drawn at low zoom"},{"credit":"Copernicus DEM © DLR e.V. 2010-2014, Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the European Union and ESA","licence":"per source (Copernicus; CC BY 4.0 and others)","licence-url":null,"name":"Mapterhorn terrain (Copernicus GLO-30 and national elevation models)","on-map":true,"url":"https://mapterhorn.com/attribution","used-for":"relief and contours"},{"credit":"ETOPO1, U.S. National Oceanic and Atmospheric Administration","licence":"public domain (NOAA)","licence-url":null,"name":"ETOPO1 via Mapzen Terrain Tiles","on-map":true,"url":"https://github.com/tilezen/joerd/blob/master/docs/attribution.md","used-for":"the sea floor"},{"credit":"GEBCO Compilation Group (2026) GEBCO&#95;2026 Grid","licence":"public domain (GEBCO terms of use)","licence-url":null,"name":"GEBCO&#95;2026 Grid","on-map":true,"url":"https://www.gebco.net/data-products/gridded-bathymetry-data","used-for":"the sea floor, when chosen"},{"credit":"Natural Earth","licence":"public domain","licence-url":null,"name":"Natural Earth","on-map":true,"url":"https://www.naturalearthdata.com","used-for":"physical names, bundled places, the land outline"},{"credit":"Pleiades: A Gazetteer of Past Places (pleiades.stoa.org)","licence":"CC BY 3.0","licence-url":"https://creativecommons.org/licenses/by/3.0/","name":"Pleiades","on-map":true,"url":"https://pleiades.stoa.org/credits","used-for":"ancient places: names, points and place cards"},{"credit":"GeoNames (geonames.org)","licence":"CC BY 4.0","licence-url":"https://creativecommons.org/licenses/by/4.0/","name":"GeoNames","on-map":true,"url":"https://www.geonames.org/about.html","used-for":"places (an extract built on this machine)"},{"credit":"Contains information from the J. Paul Getty Trust, Getty Research Institute, the Getty Thesaurus of Geographic Names, which is made available under the ODC Attribution License","licence":"ODC-By 1.0","licence-url":"https://opendatacommons.org/licenses/by/1-0/","name":"Getty Thesaurus of Geographic Names (TGN)","on-map":true,"url":"https://www.getty.edu/research/tools/vocabularies/tgn/","used-for":"places (an extract built on this machine)"},{"credit":"Cliopatria (Seshat Global History Databank), doi:10.1038/s41597-025-04516-9","licence":"CC BY 4.0","licence-url":"https://creativecommons.org/licenses/by/4.0/","name":"Seshat Cliopatria","on-map":true,"url":"https://github.com/Seshat-Global-History-Databank/cliopatria","used-for":"polity boundaries by period"},{"credit":"Ancient World Mapping Center, University of North Carolina at Chapel Hill","licence":"ODbL 1.0","licence-url":"https://opendatacommons.org/licenses/odbl/1-0/","name":"Ancient World Mapping Center","on-map":true,"url":"https://github.com/AWMC/geodata","used-for":"classical-world region names"},{"credit":"Map data courtesy of the OpenHistoricalMap project, in the public domain unless otherwise noted","licence":"CC0 unless a feature says otherwise","licence-url":"https://creativecommons.org/publicdomain/zero/1.0/","name":"OpenHistoricalMap","on-map":true,"url":"https://www.openhistoricalmap.org/copyright","used-for":"a few polity outlines"},{"credit":"Wikidata","licence":"CC0","licence-url":"https://creativecommons.org/publicdomain/zero/1.0/","name":"Wikidata","on-map":true,"url":"https://www.wikidata.org/wiki/Wikidata:Licensing","used-for":"places, heritage designations, events, picture lookups"},{"credit":"NOAA National Centers for Environmental Information, doi:10.7289/V5TD9V7K","licence":"public domain (U.S. Government work)","licence-url":null,"name":"NOAA NCEI natural hazards","on-map":true,"url":"https://www.ncei.noaa.gov/products/natural-hazards/tsunamis-earthquakes-volcanoes","used-for":"earthquakes, tsunamis and eruptions as events"},{"credit":"Global Volcanism Program, Smithsonian Institution","licence":"Smithsonian terms of use","licence-url":null,"name":"Smithsonian Global Volcanism Program","on-map":true,"url":"https://volcano.si.edu","used-for":"eruptions as events"},{"credit":"PeriodO","licence":"CC0","licence-url":"https://creativecommons.org/publicdomain/zero/1.0/","name":"PeriodO","on-map":false,"url":"https://perio.do","used-for":"period presets"}&#93;</code> | SetOnce(DatasetCredits) | Ordered dataset sources, uses, licences and attribution, including map-display flags; read at startup. |
| <code>histmersion.db.instance-lock-check-seconds</code> | Number | <code>HISTMERSION&#95;DB&#95;INSTANCE&#95;LOCK&#95;CHECK&#95;SECONDS</code> | <code>30</code> | Rebuilt | one server per database: how often the session holding the lock is checked, and the lock taken again if it died |
| <code>histmersion.db.instance-lock-server</code> | Number | <code>HISTMERSION&#95;DB&#95;INSTANCE&#95;LOCK&#95;SERVER</code> | <code>1</code> | Rebuilt | its second key; two servers on one database with different keys are not kept apart, so change it only with the space |
| <code>histmersion.db.instance-lock-space</code> | Number | <code>HISTMERSION&#95;DB&#95;INSTANCE&#95;LOCK&#95;SPACE</code> | <code>1213420621</code> | Rebuilt | the advisory lock that keeps one server per database: its first key ("HSTM" read as a number), shared by every install |
| <code>histmersion.db.password</code> | Text | <code>HISTMERSION&#95;DB&#95;PASS</code> | credential: FromEnvironment | Rebuilt |  |
| <code>histmersion.db.pool.max</code> | Number | <code>HISTMERSION&#95;DB&#95;POOL&#95;MAX</code> | <code>8</code> | Rebuilt | HikariCP connections per DataSource; the server is the only DB client, and a handful of netty threads is all that asks |
| <code>histmersion.db.url</code> | Text | <code>HISTMERSION&#95;DB&#95;URL</code> |  | Rebuilt |  |
| <code>histmersion.db.user</code> | Text | <code>HISTMERSION&#95;DB&#95;USER</code> | <code>"histmersion"</code> | Rebuilt |  |
| <code>histmersion.events.catalogues</code> | Items | <code>HISTMERSION&#95;EVENTS&#95;CATALOGUES</code> | <code>&#91;{"citation":"Global Volcanism Program, Volcanoes of the World (v. 5.x), Smithsonian Institution, compiled by Venzke, E. https://doi.org/10.5479/si.GVP.VOTW5-2024.5.2","home":"https://volcano.si.edu","id":"gvp","licence":"Smithsonian Terms of Use (non-commercial use with attribution)","title":"Smithsonian Global Volcanism Program"},{"citation":"National Geophysical Data Center / World Data Service: NCEI/WDS Global Significant Earthquake, Tsunami and Volcano Databases. NOAA National Centers for Environmental Information. https://doi.org/10.7289/V5TD9V7K","home":"https://www.ngdc.noaa.gov/hazard/","id":"noaa","licence":"public-domain","title":"NOAA NCEI Natural Hazards"},{"citation":"Wikidata (CC0), https://www.wikidata.org","home":"https://www.wikidata.org","id":"wikidata","licence":"CC0-1.0","title":"Wikidata"}&#93;</code> | Rebuilt | the event catalogues the server knows, with licence and citation |
| <code>histmersion.events.citing-articles</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;CITING&#95;ARTICLES</code> | <code>10</code> | Rebuilt | articles citing an event's sources shown with it, first by slug |
| <code>histmersion.events.corrections-limit</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;CORRECTIONS&#95;LIMIT</code> | <code>50</code> | Rebuilt | default correction page size; capped by limits.max-page |
| <code>histmersion.events.default-limit</code> | Number |  | <code>100000</code> | Rebuilt | records one run takes at most (--limit lowers it) |
| <code>histmersion.events.full-set-max</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;FULL&#95;SET&#95;MAX</code> | <code>500</code> | Rebuilt | largest event result offered as one full set in MCP paging hints |
| <code>histmersion.events.gvp.floor-year</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;GVP&#95;FLOOR&#95;YEAR</code> | <code>-9700</code> | Rebuilt | the Holocene's start: no GVP dating reaches before it (a ± is held there); none reaches after the present |
| <code>histmersion.events.gvp.outside-min-vei</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;OUTSIDE&#95;MIN&#95;VEI</code> | <code>4</code> | Rebuilt |  |
| <code>histmersion.events.gvp.page-size</code> | Number |  | <code>5000</code> | Rebuilt | the most eruptions one window may hold |
| <code>histmersion.events.gvp.region-min-vei</code> | Number |  | <code>0</code> | Rebuilt | 0 = every eruption in the region |
| <code>histmersion.events.gvp.request-interval-ms</code> | Number |  | <code>1000</code> | Rebuilt |  |
| <code>histmersion.events.gvp.url</code> | Text | <code>HISTMERSION&#95;EVENTS&#95;GVP&#95;URL</code> | <code>"https://webservices.volcano.si.edu/geoserver/GVP-VOTW/ows"</code> | Rebuilt |  |
| <code>histmersion.events.gvp.window-years</code> | Number |  | <code>1000</code> | Rebuilt | one request per this many years of start dates (no paging: the WFS took 45 s+ per &#96;startIndex&#96; page on 2026-10-14) |
| <code>histmersion.events.leads.article-km</code> | Number |  | <code>300</code> | Rebuilt | an article's catalogue leads: events this near its findings |
| <code>histmersion.events.leads.article-limit</code> | Number |  | <code>15</code> | Rebuilt |  |
| <code>histmersion.events.leads.km</code> | Number |  | <code>300</code> | Rebuilt | "N findings within … km and ±… years" of a catalogue event |
| <code>histmersion.events.leads.large-magnitude</code> | Number |  | <code>7</code> | Rebuilt |  |
| <code>histmersion.events.leads.large-vei</code> | Number |  | <code>5</code> | Rebuilt | …that are this large (or wars) |
| <code>histmersion.events.leads.years</code> | Number |  | <code>100</code> | Rebuilt |  |
| <code>histmersion.events.links.batch</code> | Number |  | <code>100</code> | Rebuilt | events per step of a candidates job |
| <code>histmersion.events.links.finding-weight</code> | Number |  | <code>0.6</code> | Rebuilt | at most, for its findings near the event |
| <code>histmersion.events.links.km</code> | Number |  | <code>150</code> | Rebuilt | a finding this far from the event… |
| <code>histmersion.events.links.max-candidates</code> | Number |  | <code>12</code> | Rebuilt | per event |
| <code>histmersion.events.links.min-name-chars</code> | Number |  | <code>5</code> | Rebuilt | shorter names are not searched for |
| <code>histmersion.events.links.min-score</code> | Number |  | <code>0.3</code> | Rebuilt |  |
| <code>histmersion.events.links.name-weight</code> | Number |  | <code>1</code> | Rebuilt | a source whose text names the event |
| <code>histmersion.events.links.near-findings</code> | Number |  | <code>12</code> | Rebuilt | findings listed on an event's card |
| <code>histmersion.events.links.sources-per-name</code> | Number |  | <code>50</code> | Rebuilt | sources read per name the index finds |
| <code>histmersion.events.links.years</code> | Number |  | <code>100</code> | Rebuilt | …and this many years from its span still counts, less |
| <code>histmersion.events.max-year</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;MAX&#95;YEAR</code> | <code>499</code> | Rebuilt |  |
| <code>histmersion.events.merge-km</code> | Number |  | <code>60</code> | Rebuilt | records of the same kind this close in space… |
| <code>histmersion.events.merge-years</code> | Number |  | <code>30</code> | Rebuilt | …and overlapping in time once widened by this are ONE event |
| <code>histmersion.events.min-year</code> | Number |  | <code>-12000</code> | Rebuilt |  |
| <code>histmersion.events.noaa.datasets</code> | Text |  | <code>"earthquakes,volcanoes,tsunamis"</code> | Rebuilt |  |
| <code>histmersion.events.noaa.outside-min-magnitude</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;OUTSIDE&#95;MIN&#95;MAGNITUDE</code> | <code>6.5</code> | Rebuilt |  |
| <code>histmersion.events.noaa.page-size</code> | Number |  | <code>200</code> | Rebuilt |  |
| <code>histmersion.events.noaa.region-min-magnitude</code> | Number |  | <code>0</code> | Rebuilt |  |
| <code>histmersion.events.noaa.request-interval-ms</code> | Number |  | <code>1000</code> | Rebuilt |  |
| <code>histmersion.events.noaa.url</code> | Text | <code>HISTMERSION&#95;EVENTS&#95;NOAA&#95;URL</code> | <code>"https://www.ngdc.noaa.gov/hazel/hazard-service/api/v1"</code> | Rebuilt |  |
| <code>histmersion.events.rederive-batch</code> | Number |  | <code>500</code> | Rebuilt | records &#96;events rederive&#96; writes in one transaction |
| <code>histmersion.events.region</code> | Text | <code>HISTMERSION&#95;EVENTS&#95;REGION</code> | <code>"-180,-90,180,90"</code> | Rebuilt | minLon,minLat,maxLon,maxLat where every event is kept (default: the world) |
| <code>histmersion.events.site-types.batch</code> | Number |  | <code>50</code> | Rebuilt |  |
| <code>histmersion.events.site-types.superclass-depth</code> | Number |  | <code>2</code> | Rebuilt | P279 steps walked from an unknown class |
| <code>histmersion.events.timeout-seconds</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;TIMEOUT</code> | <code>90</code> | Rebuilt | one catalogue request (the GVP's WFS is slow on large pages) |
| <code>histmersion.events.wikidata.api-interval-ms</code> | Number |  | <code>1000</code> | Rebuilt | wbgetentities (labels and aliases) — the Action API's pace |
| <code>histmersion.events.wikidata.api-url</code> | Text | <code>HISTMERSION&#95;EVENTS&#95;WIKIDATA&#95;API</code> | <code>"https://www.wikidata.org/w/api.php"</code> | Rebuilt |  |
| <code>histmersion.events.wikidata.batch</code> | Number |  | <code>50</code> | Rebuilt |  |
| <code>histmersion.events.wikidata.classes</code> | Text | <code>HISTMERSION&#95;EVENTS&#95;WIKIDATA&#95;CLASSES</code> | <code>"Q1261499:naval&#95;battle,Q188055:siege,Q178561:battle,Q124734:revolt,Q131569:treaty,Q198:war,Q7692360:eruption,Q7944:earthquake,Q8070:tsunami,Q8068:flood,Q43059:drought,Q168247:famine,Q44512:epidemic"</code> | Rebuilt | class → kind, the most specific first (an item in two classes takes the first one's kind) |
| <code>histmersion.events.wikidata.languages</code> | Text |  | <code>"en,de,fr,it,es,pl,el,la,tr,ru,pt,ar,fa,hi,zh,ja,ko,mul"</code> | Rebuilt | the label an event is shown under (the first of these it has; "mul" is Wikidata's label for every language) and the names searched for in the sources' text |
| <code>histmersion.events.wikidata.request-interval-ms</code> | Number | <code>HISTMERSION&#95;EVENTS&#95;WIKIDATA&#95;INTERVAL&#95;MS</code> | <code>60000</code> | Rebuilt | The query service limited anonymous clients to one request a minute during an outage on 2026-10-14: one class per minute by default (an import of every class takes ~15 min, as a job). |
| <code>histmersion.events.wikidata.sparql-url</code> | Text | <code>HISTMERSION&#95;EVENTS&#95;WIKIDATA&#95;SPARQL</code> | <code>"https://query.wikidata.org/sparql"</code> | Rebuilt |  |
| <code>histmersion.http.connect-timeout-seconds</code> | Number | <code>HISTMERSION&#95;HTTP&#95;CONNECT&#95;TIMEOUT&#95;SECONDS</code> | <code>10</code> | SetOnce(Outbound) | how long a connection may take to open |
| <code>histmersion.http.read-timeout-seconds</code> | Number | <code>HISTMERSION&#95;HTTP&#95;READ&#95;TIMEOUT&#95;SECONDS</code> | <code>60</code> | SetOnce(Outbound) | one response, from the request sent to the last byte read |
| <code>histmersion.http.stream-chunk-bytes</code> | Number | <code>HISTMERSION&#95;HTTP&#95;STREAM&#95;CHUNK&#95;BYTES</code> | <code>65536</code> | SetOnce(Outbound) | largest in-memory block of a streamed download |
| <code>histmersion.http.stream-head-bytes</code> | Number | <code>HISTMERSION&#95;HTTP&#95;STREAM&#95;HEAD&#95;BYTES</code> | <code>65536</code> | SetOnce(Outbound) | maximum response head or trailer section of a streamed download |
| <code>histmersion.http.user-agent</code> | Text | <code>HISTMERSION&#95;HTTP&#95;USER&#95;AGENT</code> | <code>"Histmersion (+https://github.com/histmersion/histmersion)"</code> | SetOnce(Outbound) | sent with every outbound request |
| <code>histmersion.init.auto</code> | Flag | <code>HISTMERSION&#95;INIT&#95;AUTO</code> | <code>true</code> | Rebuilt | on start, import the bundled gazetteer / period presets into EMPTY tables |
| <code>histmersion.init.data-dir</code> | Text | <code>HISTMERSION&#95;INIT&#95;DATA&#95;DIR</code> | <code>"db"</code> | Rebuilt | server-side dir holding places/ and periods/; the bundle's own db/ when bundled |
| <code>histmersion.init.fetch-sources</code> | Text | <code>HISTMERSION&#95;INIT&#95;FETCH&#95;SOURCES</code> | <code>"cliopatria,awmc,land,periodo"</code> | Rebuilt | what &#96;histmersion init --fetch&#96; downloads, in order |
| <code>histmersion.limits.activity-list</code> | Number | <code>HISTMERSION&#95;ACTIVITY&#95;LIST&#95;LIMIT</code> | <code>30</code> | Rebuilt | entries one page of &#96;histmersion activity&#96; shows when the caller gives no limit |
| <code>histmersion.limits.article-summary-chars</code> | Number | <code>HISTMERSION&#95;ARTICLE&#95;SUMMARY&#95;CHARS</code> | <code>80</code> | Rebuilt | an article summary shorter than this is listed by &#96;article-thin-summary&#96; |
| <code>histmersion.limits.article-versions</code> | Number | <code>HISTMERSION&#95;ARTICLE&#95;VERSIONS</code> | <code>20</code> | Rebuilt | an article's history lists at most this many saved versions, newest first |
| <code>histmersion.limits.asset-bytes</code> | Number | <code>HISTMERSION&#95;ASSET&#95;BYTES</code> | <code>16777216</code> | Rebuilt | 16 MB — largest single stored figure |
| <code>histmersion.limits.chunk-chars</code> | Number |  | <code>4000</code> | Rebuilt | max size of one FTS body chunk (tsvector caps a row at ~1 MB) |
| <code>histmersion.limits.coverage-reason-chars</code> | Number | <code>HISTMERSION&#95;COVERAGE&#95;REASON&#95;CHARS</code> | <code>500</code> | Rebuilt | the longest reason an article gives for leaving one source of its filter out |
| <code>histmersion.limits.coverage-sources</code> | Number | <code>HISTMERSION&#95;COVERAGE&#95;SOURCES</code> | <code>1000</code> | Rebuilt | an article's coverage (#958) reads at most this many of its filter's sources (citekey order); the counts stay exact |
| <code>histmersion.limits.findings</code> | Number |  | <code>4000</code> | Rebuilt | max map points per request |
| <code>histmersion.limits.full-text-chars</code> | Number | <code>HISTMERSION&#95;FULL&#95;TEXT&#95;CHARS</code> | <code>60000</code> | Rebuilt | cap on fullText=true / section=body without offset (get&#95;source) |
| <code>histmersion.limits.graph.depth</code> | Number | <code>HISTMERSION&#95;GRAPH&#95;DEPTH</code> | <code>2</code> | Rebuilt | steps walked when the caller names no depth |
| <code>histmersion.limits.graph.max-depth</code> | Number | <code>HISTMERSION&#95;GRAPH&#95;MAX&#95;DEPTH</code> | <code>4</code> | Rebuilt | the most steps a caller may ask for |
| <code>histmersion.limits.inline-bytes</code> | Number | <code>HISTMERSION&#95;INLINE&#95;BYTES</code> | <code>33554432</code> | Rebuilt | 32 MB — largest inline (base64) payload the MCP &#96;ingest&#96; tool accepts |
| <code>histmersion.limits.job-list</code> | Number | <code>HISTMERSION&#95;JOB&#95;LIST&#95;LIMIT</code> | <code>50</code> | Rebuilt | jobs one page of &#96;histmersion jobs&#96; shows when the caller gives no limit |
| <code>histmersion.limits.max-page</code> | Number | <code>HISTMERSION&#95;MAX&#95;PAGE</code> | <code>500</code> | Rebuilt | HARD cap on any &#96;limit&#96; a caller may ask for (a page, a facet list, a job listing) — an unbounded limit is a denial of service |
| <code>histmersion.limits.passages.context</code> | Number |  | <code>600</code> | Rebuilt | characters of context around a match, by default |
| <code>histmersion.limits.passages.limit</code> | Number |  | <code>10</code> | Rebuilt | passages shown when the caller gives no limit |
| <code>histmersion.limits.passages.max-context</code> | Number |  | <code>3000</code> | Rebuilt | cap on a caller's context |
| <code>histmersion.limits.passages.max-limit</code> | Number |  | <code>50</code> | Rebuilt | cap on a caller's limit |
| <code>histmersion.limits.passages.max-matches</code> | Number |  | <code>10000</code> | Rebuilt | matches counted per call before it stops ("10000+") |
| <code>histmersion.limits.passages.regex-timeout-ms</code> | Number | <code>HISTMERSION&#95;PASSAGES&#95;REGEX&#95;TIMEOUT&#95;MS</code> | <code>2000</code> | Rebuilt | a caller's regex running longer over one body is refused |
| <code>histmersion.limits.reindex-chars</code> | Number |  | <code>2000000</code> | Rebuilt | body characters re-chunked per /api/reindex call (keeps it well under the 20 s HTTP timeout) |
| <code>histmersion.limits.search</code> | Number |  | <code>20</code> | Rebuilt | default result page size |
| <code>histmersion.limits.snippet-chars</code> | Number |  | <code>240</code> | Rebuilt | ts&#95;headline budget per hit (MaxWords = this / 6) |
| <code>histmersion.limits.upload-bytes</code> | Number | <code>HISTMERSION&#95;UPLOAD&#95;BYTES</code> | <code>268435456</code> | Rebuilt | 256 MB — largest accepted POST /api/ingest upload |
| <code>histmersion.lint.max-items</code> | Number | <code>HISTMERSION&#95;LINT&#95;MAX&#95;ITEMS</code> | <code>50</code> | Rebuilt | offending rows LISTED per rule (&#96;count&#96; is always the true total) |
| <code>histmersion.lint.suggestions</code> | Number | <code>HISTMERSION&#95;LINT&#95;SUGGESTIONS</code> | <code>3</code> | Rebuilt | closest citekey prefix matches offered per dangling edge target |
| <code>histmersion.log.backlog</code> | Number |  | <code>100000</code> | Rebuilt | events kept for the table while the database is unreachable (the file has all) |
| <code>histmersion.log.batch-size</code> | Number |  | <code>500</code> | Rebuilt | the writer takes at most this many at once… |
| <code>histmersion.log.counted</code> | Text | <code>HISTMERSION&#95;LOG&#95;COUNTED</code> | <code>"/api/health,/api/tiles/,/api/basemap/,/web/"</code> | Rebuilt | request paths counted per minute (one RequestsCounted event) instead of logged one by one: GETs only |
| <code>histmersion.log.dir</code> | Text | <code>HISTMERSION&#95;LOG&#95;DIR</code> | <code>""</code> | Rebuilt | "" = &lt;runtime.data-dir&gt;/logs/structured |
| <code>histmersion.log.flush-millis</code> | Number |  | <code>200</code> | Rebuilt | …and waits at most this long for them |
| <code>histmersion.log.keep-days</code> | Number | <code>HISTMERSION&#95;LOG&#95;KEEP&#95;DAYS</code> | <code>30</code> | Rebuilt | ordinary events are deleted after this many days (table and files) |
| <code>histmersion.log.keep-problem-days</code> | Number | <code>HISTMERSION&#95;LOG&#95;KEEP&#95;PROBLEM&#95;DAYS</code> | <code>90</code> | Rebuilt | problems, failed answers and failed provider calls: kept this long |
| <code>histmersion.log.list-limit</code> | Number | <code>HISTMERSION&#95;LOG&#95;LIST&#95;LIMIT</code> | <code>100</code> | Rebuilt | events a page of the log shows when the caller gives no limit |
| <code>histmersion.log.max-bytes</code> | Number | <code>HISTMERSION&#95;LOG&#95;MAX&#95;BYTES</code> | <code>1073741824</code> | Rebuilt | at most this much each for the table and the files (1 GB); the oldest go first |
| <code>histmersion.log.max-list-limit</code> | Number | <code>HISTMERSION&#95;LOG&#95;MAX&#95;LIST&#95;LIMIT</code> | <code>1000</code> | Rebuilt | the most events one page of the log, or one problem's trace, shows |
| <code>histmersion.log.prune-every-minutes</code> | Number |  | <code>60</code> | Rebuilt | how often the retention runs |
| <code>histmersion.log.queue-size</code> | Number |  | <code>20000</code> | SetOnce(LogQueue) | events waiting for the writer; when full, new ones are counted as lost (restart only) |
| <code>histmersion.maintenance.vacuum-tables</code> | Text | <code>HISTMERSION&#95;MAINTENANCE&#95;VACUUM&#95;TABLES</code> | <code>"places,place&#95;names,place&#95;links,place&#95;descriptions,place&#95;footprints,place&#95;relations,finding&#95;places,findings"</code> | Rebuilt | what VACUUM covers when no --table is named: the tables a re-seed or a gazetteer load rewrites |
| <code>histmersion.mcp.arguments-max-chars</code> | Number | <code>HISTMERSION&#95;MCP&#95;ARGUMENTS&#95;MAX&#95;CHARS</code> | <code>67108864</code> | Rebuilt | a call whose arguments are longer (a base64 upload to &#96;ingest&#96; included) is refused before the tool runs. 0 = no cap. |
| <code>histmersion.mcp.result-max-chars</code> | Number | <code>HISTMERSION&#95;MCP&#95;RESULT&#95;MAX&#95;CHARS</code> | <code>100000</code> | Rebuilt | a longer answer is cut at a line and ends with a trailer saying how much was cut and how to read on; above get&#95;source's default slice (60 000) so a default read is never cut. 0 = no cap. |
| <code>histmersion.media.aic.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;AIC&#95;API</code> | <code>"https://api.artic.edu/api/v1"</code> | Rebuilt |  |
| <code>histmersion.media.aic.candidates</code> | Number |  | <code>20</code> | Rebuilt |  |
| <code>histmersion.media.aic.display-px</code> | Number |  | <code>843</code> | Rebuilt | the IIIF width the Art Institute caches and recommends |
| <code>histmersion.media.aic.enabled</code> | Flag | <code>HISTMERSION&#95;MEDIA&#95;AIC&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.media.aic.image-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;AIC&#95;IIIF</code> | <code>"https://www.artic.edu/iiif/2"</code> | Rebuilt | IIIF Image API |
| <code>histmersion.media.aic.licences</code> | Text |  | <code>"cc0,public-domain"</code> | Rebuilt |  |
| <code>histmersion.media.aic.max-year</code> | Number |  | <code>0</code> | Rebuilt |  |
| <code>histmersion.media.aic.per-place</code> | Number |  | <code>3</code> | Rebuilt |  |
| <code>histmersion.media.aic.request-interval-ms</code> | Number |  | <code>1000</code> | Rebuilt | the API allows 60 requests a minute |
| <code>histmersion.media.card-pictures</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;CARD&#95;PICTURES</code> | <code>4</code> | Rebuilt | maximum pictures on a place or event card |
| <code>histmersion.media.cleveland.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;CLEVELAND&#95;API</code> | <code>"https://openaccess-api.clevelandart.org/api"</code> | Rebuilt |  |
| <code>histmersion.media.cleveland.candidates</code> | Number |  | <code>20</code> | Rebuilt | records per place (one search answers them all) |
| <code>histmersion.media.cleveland.display-px</code> | Number |  | <code>0</code> | Rebuilt | the museum's own web rendition is stored |
| <code>histmersion.media.cleveland.enabled</code> | Flag | <code>HISTMERSION&#95;MEDIA&#95;CLEVELAND&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.media.cleveland.image-url</code> | Text |  | <code>""</code> | Rebuilt |  |
| <code>histmersion.media.cleveland.licences</code> | Text |  | <code>"cc0,public-domain"</code> | Rebuilt |  |
| <code>histmersion.media.cleveland.max-year</code> | Number |  | <code>0</code> | Rebuilt |  |
| <code>histmersion.media.cleveland.per-place</code> | Number |  | <code>3</code> | Rebuilt |  |
| <code>histmersion.media.cleveland.request-interval-ms</code> | Number |  | <code>1000</code> | Rebuilt |  |
| <code>histmersion.media.collections.licences</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;COLLECTIONS&#95;LICENCES</code> | <code>"cc0,public-domain,cc-by,cc-by-sa"</code> | Rebuilt |  |
| <code>histmersion.media.commons.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;COMMONS&#95;API</code> | <code>"https://commons.wikimedia.org/w/api.php"</code> | Rebuilt |  |
| <code>histmersion.media.commons.batch</code> | Number |  | <code>50</code> | Rebuilt | titles per imageinfo call |
| <code>histmersion.media.commons.licences</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;COMMONS&#95;LICENCES</code> | <code>"cc0,public-domain,cc-by,cc-by-sa"</code> | Rebuilt | Licence families stored from this provider: cc0, public-domain, cc-by, cc-by-sa. The non-commercial ones (cc-by-nc, cc-by-nc-sa) are off unless added here; no-derivatives and GFDL-only files likewise. All-rights-reserved and an unreadable licence are never stored. |
| <code>histmersion.media.commons.maxlag</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;COMMONS&#95;MAXLAG</code> | <code>5</code> | Rebuilt |  |
| <code>histmersion.media.covers.open-library-page</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;OPEN&#95;LIBRARY&#95;PAGE</code> | <code>"https://openlibrary.org"</code> | Rebuilt | the credit line's link |
| <code>histmersion.media.covers.open-library-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;OPEN&#95;LIBRARY&#95;URL</code> | <code>"https://covers.openlibrary.org"</code> | Rebuilt |  |
| <code>histmersion.media.covers.request-interval-ms</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;OPEN&#95;LIBRARY&#95;INTERVAL&#95;MS</code> | <code>3000</code> | Rebuilt | The API allows 100 ISBN/OCLC lookups per IP per 5 minutes: one per 3 s keeps under it. |
| <code>histmersion.media.covers.size</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;OPEN&#95;LIBRARY&#95;SIZE</code> | <code>"L"</code> | Rebuilt | the stored cover (S, M, L) |
| <code>histmersion.media.covers.thumb-size</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;OPEN&#95;LIBRARY&#95;THUMB&#95;SIZE</code> | <code>"M"</code> | Rebuilt | the card's thumbnail |
| <code>histmersion.media.default-limit</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;DEFAULT&#95;LIMIT</code> | <code>50</code> | Rebuilt | places/events one &#96;media import&#96; asks about by default |
| <code>histmersion.media.depicts.depicted-by</code> | Flag |  | <code>true</code> | Rebuilt | also read P1299 on the event's item |
| <code>histmersion.media.depicts.licences</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;DEPICTS&#95;LICENCES</code> | <code>"cc0,public-domain,cc-by,cc-by-sa"</code> | Rebuilt |  |
| <code>histmersion.media.depicts.per-event</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;DEPICTS&#95;PER&#95;EVENT</code> | <code>3</code> | Rebuilt | pictures kept per event (P1299 works first, then P180 files) |
| <code>histmersion.media.depicts.search-limit</code> | Number |  | <code>10</code> | Rebuilt | P180 files looked at per event |
| <code>histmersion.media.display-px</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;DISPLAY&#95;PX</code> | <code>1280</code> | Rebuilt | width of the stored rendition (the provider's own resized copy) |
| <code>histmersion.media.europeana.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;EUROPEANA&#95;API</code> | <code>"https://api.europeana.eu"</code> | Rebuilt |  |
| <code>histmersion.media.europeana.candidates</code> | Number |  | <code>20</code> | Rebuilt | records per place (one search; a Record API request per stored one) |
| <code>histmersion.media.europeana.display-px</code> | Number |  | <code>400</code> | Rebuilt | the Thumbnail API's larger width |
| <code>histmersion.media.europeana.enabled</code> | Flag | <code>HISTMERSION&#95;MEDIA&#95;EUROPEANA&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.media.europeana.exclude-data-providers</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;EUROPEANA&#95;EXCLUDE&#95;DATA&#95;PROVIDERS</code> | <code>"Natural History Museum,Naturalis,Naturkunde,Botanic Garden,Herbarium"</code> | Rebuilt |  |
| <code>histmersion.media.europeana.exclude-providers</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;EUROPEANA&#95;EXCLUDE&#95;PROVIDERS</code> | <code>"OpenUp!"</code> | Rebuilt |  |
| <code>histmersion.media.europeana.exclude-types</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;EUROPEANA&#95;EXCLUDE&#95;TYPES</code> | <code>"PreservedSpecimen,Preserved Specimen,FossilSpecimen,Fossil Specimen,LivingSpecimen,Living Specimen,Specimen"</code> | Rebuilt |  |
| <code>histmersion.media.europeana.image-url</code> | Text |  | <code>""</code> | Rebuilt |  |
| <code>histmersion.media.europeana.licences</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;EUROPEANA&#95;LICENCES</code> | <code>"cc0,public-domain,cc-by,cc-by-sa"</code> | Rebuilt |  |
| <code>histmersion.media.europeana.max-year</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;EUROPEANA&#95;MAX&#95;YEAR</code> | <code>1500</code> | Rebuilt | the last year an object may be made in |
| <code>histmersion.media.europeana.per-place</code> | Number |  | <code>3</code> | Rebuilt |  |
| <code>histmersion.media.europeana.request-interval-ms</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;EUROPEANA&#95;INTERVAL&#95;MS</code> | <code>2000</code> | Rebuilt |  |
| <code>histmersion.media.illustrations.early-pages</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;ILLUSTRATIONS&#95;EARLY&#95;PAGES</code> | <code>6</code> | Rebuilt | figures on these first pages are preferred |
| <code>histmersion.media.illustrations.max-aspect</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;ILLUSTRATIONS&#95;MAX&#95;ASPECT</code> | <code>4</code> | Rebuilt | longest side / shortest side |
| <code>histmersion.media.illustrations.max-refs</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;ILLUSTRATIONS&#95;MAX&#95;REFS</code> | <code>2</code> | Rebuilt | a figure linked from the text more often is a running header |
| <code>histmersion.media.illustrations.min-area</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;ILLUSTRATIONS&#95;MIN&#95;AREA</code> | <code>40000</code> | Rebuilt | px² |
| <code>histmersion.media.illustrations.min-side</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;ILLUSTRATIONS&#95;MIN&#95;SIDE</code> | <code>160</code> | Rebuilt | px, both sides |
| <code>histmersion.media.illustrations.page-scan-min</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;ILLUSTRATIONS&#95;PAGE&#95;SCAN&#95;MIN</code> | <code>5</code> | Rebuilt | this many figures of one portrait size are page scans |
| <code>histmersion.media.image.input-bytes</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;IMAGE&#95;INPUT&#95;BYTES</code> | <code>16777216</code> | Rebuilt | largest encoded IIIF source in bytes |
| <code>histmersion.media.image.input-pixels</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;IMAGE&#95;INPUT&#95;PIXELS</code> | <code>40000000</code> | Rebuilt | most decoded pixels in an IIIF source |
| <code>histmersion.media.image.output-bytes</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;IMAGE&#95;OUTPUT&#95;BYTES</code> | <code>16777216</code> | Rebuilt | largest encoded IIIF response in bytes |
| <code>histmersion.media.image.output-pixels</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;IMAGE&#95;OUTPUT&#95;PIXELS</code> | <code>16000000</code> | Rebuilt | most pixels in a resized IIIF image |
| <code>histmersion.media.import-batch</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;IMPORT&#95;BATCH</code> | <code>50</code> | Rebuilt | An import JOB (&#96;media import wikidata&#96; without --dry-run) asks about this many Wikidata items at a time and records each batch before the next, so a stopped job resumes where it was. |
| <code>histmersion.media.loc.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;LOC&#95;API</code> | <code>"https://www.loc.gov"</code> | Rebuilt |  |
| <code>histmersion.media.loc.candidates</code> | Number |  | <code>10</code> | Rebuilt | maps read per place (an item request each) |
| <code>histmersion.media.loc.display-px</code> | Number |  | <code>1280</code> | Rebuilt |  |
| <code>histmersion.media.loc.enabled</code> | Flag | <code>HISTMERSION&#95;MEDIA&#95;LOC&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.media.loc.image-url</code> | Text |  | <code>""</code> | Rebuilt |  |
| <code>histmersion.media.loc.licences</code> | Text |  | <code>"public-domain"</code> | Rebuilt |  |
| <code>histmersion.media.loc.max-year</code> | Number |  | <code>1928</code> | Rebuilt | US works published before 1929 are in the public domain |
| <code>histmersion.media.loc.per-place</code> | Number |  | <code>2</code> | Rebuilt |  |
| <code>histmersion.media.loc.request-interval-ms</code> | Number |  | <code>3000</code> | Rebuilt | one every 3 s: well under loc.gov's published API limits |
| <code>histmersion.media.max-bytes</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;MAX&#95;BYTES</code> | <code>8000000</code> | Rebuilt | a rendition larger than this is not stored |
| <code>histmersion.media.max-limit</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;MAX&#95;LIMIT</code> | <code>500</code> | Rebuilt | the most one run takes, whatever --limit says |
| <code>histmersion.media.max-redirects</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;MAX&#95;REDIRECTS</code> | <code>32</code> | Rebuilt | most redirects followed for an Open Library cover request |
| <code>histmersion.media.max-retries</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;MAX&#95;RETRIES</code> | <code>5</code> | Rebuilt | retries of one request after a 429/5xx/maxlag answer |
| <code>histmersion.media.max-retry-after-seconds</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;MAX&#95;RETRY&#95;AFTER</code> | <code>60</code> | Rebuilt | a longer Retry-After gives up on the request instead |
| <code>histmersion.media.met.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;MET&#95;API</code> | <code>"https://collectionapi.metmuseum.org/public/collection"</code> | Rebuilt |  |
| <code>histmersion.media.met.candidates</code> | Number |  | <code>20</code> | Rebuilt | objects read per place (one request each) |
| <code>histmersion.media.met.display-px</code> | Number |  | <code>0</code> | Rebuilt | the Met's own web-large rendition is stored |
| <code>histmersion.media.met.enabled</code> | Flag | <code>HISTMERSION&#95;MEDIA&#95;MET&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.media.met.image-url</code> | Text |  | <code>""</code> | Rebuilt |  |
| <code>histmersion.media.met.licences</code> | Text |  | <code>"cc0,public-domain"</code> | Rebuilt |  |
| <code>histmersion.media.met.max-year</code> | Number |  | <code>0</code> | Rebuilt |  |
| <code>histmersion.media.met.per-place</code> | Number |  | <code>3</code> | Rebuilt | objects kept per place |
| <code>histmersion.media.met.refusal-backoff-seconds</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;MET&#95;REFUSAL&#95;BACKOFF&#95;SECONDS</code> | <code>"60,300"</code> | Rebuilt |  |
| <code>histmersion.media.met.request-interval-ms</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;MET&#95;INTERVAL&#95;MS</code> | <code>250</code> | Rebuilt | The Met documents a limit of 80 requests a second (metmuseum.github.io); 4 a second is far under it, yet its firewall answered 403 after ~100 places (~2 000 requests) of a run. A 403 after answers is taken as rate limiting: the request waits each step below and is asked again, and the run's pace halves from the first refusal (to 16× slower at most); when the steps run out the run stops, the places asked so far recorded, so the next run goes on from there. |
| <code>histmersion.media.open-context.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;OPEN&#95;CONTEXT&#95;API</code> | <code>"https://opencontext.org"</code> | Rebuilt |  |
| <code>histmersion.media.open-context.candidates</code> | Number |  | <code>20</code> | Rebuilt | records per place (one search answers them; an item request per stored one) |
| <code>histmersion.media.open-context.display-px</code> | Number |  | <code>0</code> | Rebuilt | Open Context's own preview rendition is stored |
| <code>histmersion.media.open-context.enabled</code> | Flag | <code>HISTMERSION&#95;MEDIA&#95;OPEN&#95;CONTEXT&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.media.open-context.image-url</code> | Text |  | <code>""</code> | Rebuilt |  |
| <code>histmersion.media.open-context.licences</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;OPEN&#95;CONTEXT&#95;LICENCES</code> | <code>"cc0,public-domain,cc-by,cc-by-sa"</code> | Rebuilt |  |
| <code>histmersion.media.open-context.max-year</code> | Number |  | <code>0</code> | Rebuilt |  |
| <code>histmersion.media.open-context.per-place</code> | Number |  | <code>3</code> | Rebuilt |  |
| <code>histmersion.media.open-context.request-interval-ms</code> | Number |  | <code>2000</code> | Rebuilt |  |
| <code>histmersion.media.per-property</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;PER&#95;PROPERTY</code> | <code>1</code> | Rebuilt | pictures kept per statement kind (the best-ranked first) |
| <code>histmersion.media.pleiades.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;PLEIADES&#95;API</code> | <code>"https://pleiades.stoa.org"</code> | Rebuilt |  |
| <code>histmersion.media.pleiades.candidates</code> | Number |  | <code>0</code> | Rebuilt | not used: a place record is read whole |
| <code>histmersion.media.pleiades.display-px</code> | Number |  | <code>0</code> | Rebuilt |  |
| <code>histmersion.media.pleiades.enabled</code> | Flag | <code>HISTMERSION&#95;MEDIA&#95;PLEIADES&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.media.pleiades.image-url</code> | Text |  | <code>""</code> | Rebuilt |  |
| <code>histmersion.media.pleiades.licences</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;PLEIADES&#95;LICENCES</code> | <code>"cc0,public-domain,cc-by,cc-by-sa"</code> | Rebuilt |  |
| <code>histmersion.media.pleiades.max-year</code> | Number |  | <code>0</code> | Rebuilt |  |
| <code>histmersion.media.pleiades.per-place</code> | Number |  | <code>3</code> | Rebuilt | linked files kept per place, in the record's order |
| <code>histmersion.media.pleiades.request-interval-ms</code> | Number |  | <code>1000</code> | Rebuilt | one place record a second (Pleiades asks for bulk use of its dumps) |
| <code>histmersion.media.request-interval-ms</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;REQUEST&#95;INTERVAL&#95;MS</code> | <code>500</code> | Rebuilt | the least time between two requests to one host |
| <code>histmersion.media.same-site-km</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;SAME&#95;SITE&#95;KM</code> | <code>3</code> | Rebuilt | A site's card shows a picture stored for an EQUIVALENT place too: one with the same Wikidata item, an old id merged into it, or another gazetteer's point of the same name within this distance (Pleiades and GeoNames both list Göbekli Tepe; the picture came in for one of them). |
| <code>histmersion.media.samples</code> | Number |  | <code>20</code> | Rebuilt | matches a collection dry run lists for a person to judge |
| <code>histmersion.media.smithsonian.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;SMITHSONIAN&#95;API</code> | <code>"https://api.si.edu/openaccess/api/v1.0"</code> | Rebuilt |  |
| <code>histmersion.media.smithsonian.candidates</code> | Number |  | <code>20</code> | Rebuilt | records per place (one search answers them) |
| <code>histmersion.media.smithsonian.display-px</code> | Number |  | <code>0</code> | Rebuilt | the Smithsonian's own screen image is stored |
| <code>histmersion.media.smithsonian.enabled</code> | Flag | <code>HISTMERSION&#95;MEDIA&#95;SMITHSONIAN&#95;ENABLED</code> | <code>true</code> | Rebuilt |  |
| <code>histmersion.media.smithsonian.exclude-providers</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;SMITHSONIAN&#95;EXCLUDE&#95;PROVIDERS</code> | <code>"NMNHBIRDS,NMNHBOTANY,NMNHENTO,NMNHFISHES,NMNHHERPS,NMNHINV,NMNHMAMMALS,NMNHMINSCI,NMNHPALEO"</code> | Rebuilt |  |
| <code>histmersion.media.smithsonian.image-url</code> | Text |  | <code>""</code> | Rebuilt |  |
| <code>histmersion.media.smithsonian.licences</code> | Text |  | <code>"cc0"</code> | Rebuilt |  |
| <code>histmersion.media.smithsonian.max-year</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;SMITHSONIAN&#95;MAX&#95;YEAR</code> | <code>1500</code> | Rebuilt | the last year an object may be made in |
| <code>histmersion.media.smithsonian.per-place</code> | Number |  | <code>3</code> | Rebuilt |  |
| <code>histmersion.media.smithsonian.request-interval-ms</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;SMITHSONIAN&#95;INTERVAL&#95;MS</code> | <code>4000</code> | Rebuilt |  |
| <code>histmersion.media.thumb-px</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;THUMB&#95;PX</code> | <code>330</code> | Rebuilt | width of the card thumbnail; both are Wikimedia standard thumbnail widths |
| <code>histmersion.media.thumbnail-timeout-seconds</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;THUMBNAIL&#95;TIMEOUT&#95;SECONDS</code> | <code>60</code> | Rebuilt | converter budget for a local cover thumbnail, in seconds |
| <code>histmersion.media.timeout-seconds</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;TIMEOUT</code> | <code>30</code> | Rebuilt | one request |
| <code>histmersion.media.user-agent</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;USER&#95;AGENT</code> | <code>"Histmersion (+https://github.com/histmersion/histmersion)"</code> | Rebuilt |  |
| <code>histmersion.media.wikidata.api-url</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;WIKIDATA&#95;API</code> | <code>"https://www.wikidata.org/w/api.php"</code> | Rebuilt |  |
| <code>histmersion.media.wikidata.batch</code> | Number |  | <code>50</code> | Rebuilt | ids per wbgetentities call (the API's limit without a bot flag) |
| <code>histmersion.media.wikidata.event-properties</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;EVENT&#95;PROPERTIES</code> | <code>"P18:image"</code> | Rebuilt |  |
| <code>histmersion.media.wikidata.maxlag</code> | Number | <code>HISTMERSION&#95;MEDIA&#95;WIKIDATA&#95;MAXLAG</code> | <code>0</code> | Rebuilt | Not sent by default (0): Wikidata counts its QUERY SERVICE's lag in maxlag (17.7 s on 2026-10-10, for hours), which is meant to slow down editing bots — a read of 50 items is no edit, and with it every run waited and gave up. Set it (5 is the editing bots' value) to make reads wait too. A 429 / Retry-After / maxlag answer is honoured either way. |
| <code>histmersion.media.wikidata.place-properties</code> | Text | <code>HISTMERSION&#95;MEDIA&#95;PLACE&#95;PROPERTIES</code> | <code>"P18:image,P242:locator-map,P3311:plan,P8592:aerial-view,P15:route-map"</code> | Rebuilt | statement → role; a place reads all of these, an event &#96;event-properties&#96;. (P15 is Wikidata's "route map"; a site plan is P3311 "image of design plans".) |
| <code>histmersion.merge-history.ledger-limit</code> | Number | <code>HISTMERSION&#95;MERGE&#95;HISTORY&#95;LEDGER&#95;LIMIT</code> | <code>200</code> | Rebuilt | default number of merge ledger entries returned |
| <code>histmersion.merge-history.list-limit</code> | Number | <code>HISTMERSION&#95;MERGE&#95;HISTORY&#95;LIST&#95;LIMIT</code> | <code>50</code> | Rebuilt | default number of merge histories listed |
| <code>histmersion.merge-history.queue-label-chars</code> | Number | <code>HISTMERSION&#95;MERGE&#95;HISTORY&#95;QUEUE&#95;LABEL&#95;CHARS</code> | <code>60</code> | Rebuilt | Unicode characters retained from queue text in ledger labels |
| <code>histmersion.merge.apply-wait-seconds</code> | Number | <code>HISTMERSION&#95;MERGE&#95;APPLY&#95;WAIT&#95;SECONDS</code> | <code>20</code> | Rebuilt | &#96;merge apply&#96; answers &#96;running&#96; (a job to follow) after this long |
| <code>histmersion.merge.auto-merge</code> | Number | <code>HISTMERSION&#95;MERGE&#95;AUTO</code> | <code>14</code> | Rebuilt | at or above, with no hard flag (two DOIs, years &gt; 1 apart): merge |
| <code>histmersion.merge.finding-near-at-least</code> | Number | <code>HISTMERSION&#95;MERGE&#95;FINDING&#95;NEAR&#95;AT&#95;LEAST</code> | <code>0.6</code> | Rebuilt | two findings of a merged pair whose claim words overlap this much (Jaccard, periods overlapping): near-duplicates |
| <code>histmersion.merge.finding-within-km</code> | Number | <code>HISTMERSION&#95;MERGE&#95;FINDING&#95;WITHIN&#95;KM</code> | <code>50</code> | Rebuilt | two findings of a merged pair this close are at the same place |
| <code>histmersion.merge.minhash-seed</code> | Number | <code>HISTMERSION&#95;MERGE&#95;MINHASH&#95;SEED</code> | <code>-1640531527</code> | Rebuilt | permutation seed for deterministic OCR body sketches; defaults to master's seed |
| <code>histmersion.merge.minhash-size</code> | Number | <code>HISTMERSION&#95;MERGE&#95;MINHASH&#95;SIZE</code> | <code>64</code> | Rebuilt | hash functions per OCR body sketch (MinHash of 5-word shingles) |
| <code>histmersion.merge.new-at-most</code> | Number | <code>HISTMERSION&#95;MERGE&#95;NEW&#95;AT&#95;MOST</code> | <code>4</code> | Rebuilt | at or below: a different work. In between: the user decides |
| <code>histmersion.merge.place-overlap-at-least</code> | Number | <code>HISTMERSION&#95;MERGE&#95;PLACE&#95;OVERLAP&#95;AT&#95;LEAST</code> | <code>0.8</code> | Rebuilt | …or the shapes overlap this much (intersection over union) |
| <code>histmersion.merge.place-within-km</code> | Number | <code>HISTMERSION&#95;MERGE&#95;PLACE&#95;WITHIN&#95;KM</code> | <code>5</code> | Rebuilt | a bundle's place with no id here: the same as a place here with its label and kind when the points are this close |
| <code>histmersion.merge.weights.alias</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;ALIAS</code> | <code>8</code> | Rebuilt | one side's citekey is an old citekey (alias) of the other |
| <code>histmersion.merge.weights.authors-disjoint</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;AUTHORS&#95;DISJOINT</code> | <code>-5</code> | Rebuilt |  |
| <code>histmersion.merge.weights.authors-first</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;AUTHORS&#95;FIRST</code> | <code>4</code> | Rebuilt | the first author the same |
| <code>histmersion.merge.weights.authors-overlap</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;AUTHORS&#95;OVERLAP</code> | <code>2</code> | Rebuilt | at least half of them |
| <code>histmersion.merge.weights.authors-same</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;AUTHORS&#95;SAME</code> | <code>6</code> | Rebuilt | every author on both sides, any order, initials compatible |
| <code>histmersion.merge.weights.body-differs</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;BODY&#95;DIFFERS</code> | <code>-4</code> | Rebuilt | MinHash below body-differs-below |
| <code>histmersion.merge.weights.body-differs-below</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;BODY&#95;DIFFERS&#95;BELOW</code> | <code>0.1</code> | Rebuilt |  |
| <code>histmersion.merge.weights.body-edition</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;BODY&#95;EDITION</code> | <code>2</code> | Rebuilt | MinHash at least body-edition-at-least: perhaps another edition |
| <code>histmersion.merge.weights.body-edition-at-least</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;BODY&#95;EDITION&#95;AT&#95;LEAST</code> | <code>0.3</code> | Rebuilt |  |
| <code>histmersion.merge.weights.body-same</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;BODY&#95;SAME</code> | <code>8</code> | Rebuilt | the same OCR body, or MinHash at least body-same-at-least |
| <code>histmersion.merge.weights.body-same-at-least</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;BODY&#95;SAME&#95;AT&#95;LEAST</code> | <code>0.8</code> | Rebuilt |  |
| <code>histmersion.merge.weights.title-differs</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;TITLE&#95;DIFFERS</code> | <code>-6</code> | Rebuilt |  |
| <code>histmersion.merge.weights.title-fingerprint</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;TITLE&#95;FINGERPRINT</code> | <code>9</code> | Rebuilt | the same words, any order, case and accents |
| <code>histmersion.merge.weights.title-main</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;TITLE&#95;MAIN</code> | <code>7</code> | Rebuilt | the same main title, the subtitle differs or is missing |
| <code>histmersion.merge.weights.title-similar</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;TITLE&#95;SIMILAR</code> | <code>5</code> | Rebuilt | Jaro-Winkler of the folded titles at least title-similar-at-least |
| <code>histmersion.merge.weights.title-similar-at-least</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;TITLE&#95;SIMILAR&#95;AT&#95;LEAST</code> | <code>0.92</code> | Rebuilt |  |
| <code>histmersion.merge.weights.title-tokens</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;TITLE&#95;TOKENS</code> | <code>2</code> | Rebuilt | word-set Jaccard at least title-tokens-at-least |
| <code>histmersion.merge.weights.title-tokens-at-least</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;TITLE&#95;TOKENS&#95;AT&#95;LEAST</code> | <code>0.7</code> | Rebuilt |  |
| <code>histmersion.merge.weights.venue-differs</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;VENUE&#95;DIFFERS</code> | <code>-0.5</code> | Rebuilt |  |
| <code>histmersion.merge.weights.venue-equal</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;VENUE&#95;EQUAL</code> | <code>1</code> | Rebuilt |  |
| <code>histmersion.merge.weights.year-equal</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;YEAR&#95;EQUAL</code> | <code>3</code> | Rebuilt |  |
| <code>histmersion.merge.weights.year-far</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;YEAR&#95;FAR</code> | <code>-2</code> | Rebuilt |  |
| <code>histmersion.merge.weights.year-near</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;YEAR&#95;NEAR</code> | <code>1.5</code> | Rebuilt | one year apart: online first vs print |
| <code>histmersion.merge.weights.year-reprint</code> | Number | <code>HISTMERSION&#95;MERGE&#95;W&#95;YEAR&#95;REPRINT</code> | <code>0.5</code> | Rebuilt | further apart, and a citekey, alias or note says the other year |
| <code>histmersion.people.roles.anonymous</code> | Items | <code>HISTMERSION&#95;ROLES&#95;ANONYMOUS</code> | <code>&#91;"instance.read"&#93;</code> | Rebuilt | what a request the server admits as no one may do: the public operations |
| <code>histmersion.people.roles.owner</code> | Items | <code>HISTMERSION&#95;ROLES&#95;OWNER</code> | <code>&#91;"&#42;"&#93;</code> | Rebuilt | every permission: the default of auth.trusted-as |
| <code>histmersion.people.roles.reader</code> | Items | <code>HISTMERSION&#95;ROLES&#95;READER</code> | <code>&#91;"instance.read","settings.read","library.read","catalogue.read"&#93;</code> | Rebuilt | reads the instance, settings, library and catalogue |
| <code>histmersion.periods.max-year</code> | Number | <code>HISTMERSION&#95;PERIODS&#95;MAX&#95;YEAR</code> | <code>2100</code> | Rebuilt | an imported period whose span lies outside min-year..max-year is skipped (OutOfRange) |
| <code>histmersion.periods.min-year</code> | Number | <code>HISTMERSION&#95;PERIODS&#95;MIN&#95;YEAR</code> | <code>-3000000</code> | Rebuilt | an imported period whose span lies outside min-year..max-year is skipped (OutOfRange) |
| <code>histmersion.periods.periodo-collections</code> | Text | <code>HISTMERSION&#95;PERIODO&#95;COLLECTIONS</code> | <code>"p0ds9qj,p0m64td,p0qk76z"</code> | Rebuilt | authorities &#96;periods fetch periodo&#96; imports when none is named (comma-separated PeriodO ids): the BSA's periods of Greece, EAMENA's Near East and North Africa, the UCLA Egyptology chronology |
| <code>histmersion.periods.periodo-url</code> | Text | <code>HISTMERSION&#95;PERIODO&#95;URL</code> | <code>"https://n2t.net/ark:/99152/p0d.json"</code> | Rebuilt | the PeriodO dump (CC0) &#96;periods fetch periodo&#96; reads |
| <code>histmersion.periods.seed-file</code> | Text |  | <code>"periods/periodo-seed.json"</code> | Rebuilt | the bundled presets, relative to init.data-dir |
| <code>histmersion.personal.list-limit</code> | Number | <code>HISTMERSION&#95;PERSONAL&#95;LIST&#95;LIMIT</code> | <code>200</code> | Rebuilt | how many a list shows when the caller gives no limit (at most 1000) |
| <code>histmersion.personal.note-length</code> | Number | <code>HISTMERSION&#95;PERSONAL&#95;NOTE&#95;LENGTH</code> | <code>50000</code> | Rebuilt | the longest note, in characters, after its line ends and trailing blanks are tidied |
| <code>histmersion.places.children-limit</code> | Number |  | <code>200</code> | Rebuilt | max children listed for one place |
| <code>histmersion.places.fetch-connect-timeout-seconds</code> | Number | <code>HISTMERSION&#95;PLACES&#95;FETCH&#95;CONNECT&#95;TIMEOUT</code> | <code>30</code> | Rebuilt | how long it waits for the connection |
| <code>histmersion.places.fetch-timeout-seconds</code> | Number | <code>HISTMERSION&#95;PLACES&#95;FETCH&#95;TIMEOUT</code> | <code>120</code> | Rebuilt | a network gazetteer (&#96;places fetch cliopatria&#124;awmc&#124;chronontology&#96;, init's fetch-sources) is one download (Cliopatria's zip is tens of MB), through the client the host lends its plugin: how long the download waits for the answer |
| <code>histmersion.places.geo-max-limit</code> | Number | <code>HISTMERSION&#95;PLACES&#95;GEO&#95;MAX&#95;LIMIT</code> | <code>2000</code> | Rebuilt | cap on /api/places/geo's &#96;limit&#96; (the map's areas and sites), apart from limits.max-page: over a whole range the area layer asks for every state alive in it (1 744 over -3000..2000, ~7 MB of simplified outlines; a year has under 200) |
| <code>histmersion.places.geocode-placeholder-min</code> | Number | <code>HISTMERSION&#95;GEOCODE&#95;PLACEHOLDER&#95;MIN</code> | <code>4</code> | Rebuilt | the geocoder (#981): Pleiades files many rough locations at ONE grid point (17 places, three of them "Mesopotamia", at 37.5 N 37.5 E); a point shared by this many places ranks last |
| <code>histmersion.places.geocode-repair-km</code> | Number | <code>HISTMERSION&#95;GEOCODE&#95;REPAIR&#95;KM</code> | <code>100</code> | Rebuilt | &#96;lint --rule finding-geocode&#96; moves only points that land farther away |
| <code>histmersion.places.import-batch</code> | Number |  | <code>400</code> | Rebuilt | features per POST /api/places/import (keeps request bodies small) |
| <code>histmersion.places.modern-from</code> | Number | <code>HISTMERSION&#95;PLACES&#95;MODERN&#95;FROM</code> | <code>1500</code> | Rebuilt | a view at a time (the map at a year, place search/suggestions, children and tree with a time) shows present-day places (Natural Earth cities, undated GeoNames/Wikidata places) only from this year on — before it, "Kraków" would sit among the sites of 1400 BCE |
| <code>histmersion.places.placeholder-area-share</code> | Number | <code>HISTMERSION&#95;PLACEHOLDER&#95;AREA&#95;SHARE</code> | <code>0.25</code> | Rebuilt | a finding whose point is a PLACEHOLDER (an atlas grid square's centre, or the point the geocoder gives a region's name) belongs to what its NAME resolves to and to the areas that cover at least this share of that place's shape — not to the sites near the point: 12 findings on "Greece" at 37.5 N 22.5 E had joined Tegea and the Peloponnese (15 % of Greece; Mycenaean Greece covers 30-43 %) |
| <code>histmersion.places.point-tolerance-km</code> | Number | <code>HISTMERSION&#95;PLACE&#95;TOLERANCE&#95;KM</code> | <code>10</code> | Rebuilt | a POINT place (a Pleiades site) contains findings within this radius |
| <code>histmersion.places.search-candidates</code> | Number | <code>HISTMERSION&#95;PLACES&#95;SEARCH&#95;CANDIDATES</code> | <code>200</code> | Rebuilt | place search ranks at most this many names that start with the words, and, when the exact and starting matches are fewer than the rows asked, this many places whose names contain them |
| <code>histmersion.places.search-limit</code> | Number |  | <code>20</code> | Rebuilt | default rows from /api/places?q= |
| <code>histmersion.places.seed-dir</code> | Text | <code>HISTMERSION&#95;PLACES&#95;DIR</code> | <code>"db/places"</code> | Rebuilt | HOST directory &#96;histmersion places seed&#96; imports from |
| <code>histmersion.places.shape-cache-bytes</code> | Number | <code>HISTMERSION&#95;PLACES&#95;SHAPE&#95;CACHE&#95;BYTES</code> | <code>33554432</code> | Rebuilt | bytes of GeoJSON kept in memory for the cards of places drawn as the union of their parts (a polity across all its periods takes up to a second to union); kept until the places change; 0 keeps none |
| <code>histmersion.places.sources.batch</code> | Number |  | <code>1000</code> | Rebuilt | records per transaction |
| <code>histmersion.places.sources.dir</code> | Text | <code>HISTMERSION&#95;GAZETTEER&#95;DIR</code> | <code>""</code> | Rebuilt | the pinned extracts (&#42;.ndjson.gz); "" = $XDG&#95;CACHE&#95;HOME/histmersion/gazetteer, else ~/.cache/histmersion/gazetteer |
| <code>histmersion.places.sources.download-timeout-seconds</code> | Number |  | <code>1800</code> | Rebuilt | fetching a pinned extract that is missing (only when its pin has a url) |
| <code>histmersion.places.sources.lpf-dir</code> | Text | <code>HISTMERSION&#95;GAZETTEER&#95;LPF&#95;DIR</code> | <code>""</code> | Rebuilt | LPF files to import (&#42;.json &#42;.jsonld &#42;.geojson &#42;.ndjson &#42;.tsv); "" = &lt;data dir&gt;/gazetteer/lpf |
| <code>histmersion.places.sources.manifest</code> | Text | <code>HISTMERSION&#95;GAZETTEER&#95;MANIFEST</code> | <code>"gazetteer/extracts.json"</code> | Rebuilt | the pins (file, version, sha256, url), relative to init.data-dir |
| <code>histmersion.places.sources.max-lpf-mb</code> | Number |  | <code>512</code> | Rebuilt | a FeatureCollection is read whole; a bigger file must be NDJSON (a feature per line) |
| <code>histmersion.places.sources.open-start-window-years</code> | Number | <code>HISTMERSION&#95;GAZETTEER&#95;OPEN&#95;START&#95;WINDOW&#95;YEARS</code> | <code>300</code> | Rebuilt | A GeoNames/Wikidata place with an end and no start (a state "dissolved 1769", inception unknown) is seen by time filters only this many years before its end — an unknown start is not "since forever". Applied at import (re-run &#96;places load &lt;source&gt; --apply&#96; after changing it); V074 fixed the rows stored before it with the default. |
| <code>histmersion.places.sources.point-area-fix-batch</code> | Number |  | <code>2000</code> | Rebuilt |  |
| <code>histmersion.places.sources.point-area-fix-seconds</code> | Number |  | <code>20</code> | Rebuilt |  |
| <code>histmersion.places.sources.point-area-kinds</code> | Text | <code>HISTMERSION&#95;GAZETTEER&#95;POINT&#95;AREA&#95;KINDS</code> | <code>"region,polity,people"</code> | Rebuilt | A GeoNames/Wikidata record of these kinds (comma-separated) whose geometry is only a POINT is not kept as a place of its own: a region is a shape, and a dot for it is noise on the map, in name search and in finding matches. It still JOINS a place its ids name (a seed region gets its names, links and class). "" keeps every record. &#96;lint --rule place-imported-point-area&#96; lists the ones stored before (2026-10-09); &#96;--fix&#96; removes them, &#96;point-area-fix-batch&#96; places per transaction, for at most &#96;point-area-fix-seconds&#96; per call (the CLI calls again). |
| <code>histmersion.places.tree-depth</code> | Number |  | <code>6</code> | Rebuilt | world &gt; macro-region &gt; region &gt; polity &gt; site is 5 |
| <code>histmersion.places.tree-limit</code> | Number |  | <code>500</code> | Rebuilt | max rows in one hierarchy walk |
| <code>histmersion.plugin-host.call-seconds</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;CALL&#95;SECONDS</code> | <code>120</code> | Rebuilt | the longest one call into a plugin may take; an overrun is answered at once as unavailable, the plugin's thread interrupted |
| <code>histmersion.plugin-host.launches.diagnostics</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;LAUNCHES&#95;DIAGNOSTICS</code> | <code>4000</code> | Rebuilt | how much of a launch's standard error is kept, in bytes |
| <code>histmersion.plugin-host.launches.drain</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;LAUNCHES&#95;DRAIN</code> | <code>2000</code> | Rebuilt | how long a launch's output is still read after it exited, in milliseconds |
| <code>histmersion.plugin-host.launches.grace</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;LAUNCHES&#95;GRACE</code> | <code>1000</code> | Rebuilt | how long a launch that overran is given to stop, in milliseconds |
| <code>histmersion.plugin-host.launches.output</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;LAUNCHES&#95;OUTPUT</code> | <code>1048576</code> | Rebuilt | the most standard output one launch may write, in bytes |
| <code>histmersion.plugin-host.launches.time</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;LAUNCHES&#95;TIME</code> | <code>300000</code> | Rebuilt | the longest one launch may take, whatever the plugin asks, in milliseconds |
| <code>histmersion.plugin-host.runtimes.diagnostics</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;RUNTIMES&#95;DIAGNOSTICS</code> | <code>4000</code> | Rebuilt | how much of a run's standard error is kept, in bytes |
| <code>histmersion.plugin-host.runtimes.drain</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;RUNTIMES&#95;DRAIN</code> | <code>5000</code> | Rebuilt | how long a run's output is still read after it exited, in milliseconds |
| <code>histmersion.plugin-host.runtimes.grace</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;RUNTIMES&#95;GRACE</code> | <code>5000</code> | Rebuilt | how long a run that overran is given to stop, in milliseconds |
| <code>histmersion.plugin-host.runtimes.inherit</code> | Items | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;RUNTIMES&#95;INHERIT</code> | <code>&#91;&#93;</code> | Rebuilt | Every program the server starts gets PATH, HOME, the user, shell, locale, time zone and temporary folder of the server's environment and nothing else of it: not its API keys nor the database password. These names of the server's environment are passed to the AI runtimes as well, e.g. &#91;"OPENAI&#95;API&#95;KEY"&#93; for codex with use-api-key. |
| <code>histmersion.plugin-host.runtimes.output</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;RUNTIMES&#95;OUTPUT</code> | <code>67108864</code> | Rebuilt | the most output one run may write, in bytes |
| <code>histmersion.plugin-host.secret-variables</code> | Items | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;SECRET&#95;VARIABLES</code> | <code>&#91;&#93;</code> | Rebuilt | A plugin's credential written &#96;env:NAME&#96; may name a variable that starts with HISTMERSION&#95;PLUGIN&#95;SECRET&#95;, or one listed here; any other is refused, so a plugin setting cannot read the server's own secrets. |
| <code>histmersion.plugin-host.tools.calibredb.grace</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;TOOLS&#95;CALIBREDB&#95;GRACE</code> | <code>250</code> | Rebuilt | how long a calibredb run that overran is given to stop, in milliseconds |
| <code>histmersion.plugin-host.tools.calibredb.output</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;TOOLS&#95;CALIBREDB&#95;OUTPUT</code> | <code>16777216</code> | Rebuilt | the most output one calibredb run may write, in bytes |
| <code>histmersion.plugin-host.tools.calibredb.time</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;TOOLS&#95;CALIBREDB&#95;TIME</code> | <code>20000</code> | Rebuilt | the longest one calibredb run may take, in milliseconds |
| <code>histmersion.plugin-host.tools.sqlite3.grace</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;TOOLS&#95;SQLITE3&#95;GRACE</code> | <code>250</code> | Rebuilt | how long a sqlite3 run that overran is given to stop, in milliseconds |
| <code>histmersion.plugin-host.tools.sqlite3.output</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;TOOLS&#95;SQLITE3&#95;OUTPUT</code> | <code>16777216</code> | Rebuilt | the most output one sqlite3 run may write, in bytes |
| <code>histmersion.plugin-host.tools.sqlite3.time</code> | Number | <code>HISTMERSION&#95;PLUGIN&#95;HOST&#95;TOOLS&#95;SQLITE3&#95;TIME</code> | <code>10000</code> | Rebuilt | the longest one sqlite3 run may take, in milliseconds |
| <code>histmersion.query.max-cell-chars</code> | Number | <code>HISTMERSION&#95;QUERY&#95;MAX&#95;CELL&#95;CHARS</code> | <code>2000</code> | Rebuilt | a single cell is truncated at this many chars (ocr&#95;markdown is megabytes) |
| <code>histmersion.query.max-rows</code> | Number | <code>HISTMERSION&#95;QUERY&#95;MAX&#95;ROWS</code> | <code>500</code> | Rebuilt | row cap; a result hitting it comes back marked truncated |
| <code>histmersion.query.password</code> | Text | <code>HISTMERSION&#95;QUERY&#95;PASS</code> | credential: FromEnvironment | Rebuilt |  |
| <code>histmersion.query.timeout-ms</code> | Number | <code>HISTMERSION&#95;QUERY&#95;TIMEOUT&#95;MS</code> | <code>10000</code> | Rebuilt | SET LOCAL statement&#95;timeout for &#96;histmersion query&#96; (read-only txn) |
| <code>histmersion.query.user</code> | Text | <code>HISTMERSION&#95;QUERY&#95;USER</code> | <code>"histmersion&#95;query"</code> | Rebuilt | &#96;query&#96; does NOT run as the application role (which is typically a superuser, i.e. &#96;pg&#95;read&#95;file&#96; and friends). Migration V011 creates a &#96;histmersion&#95;query&#96; LOGIN role that holds nothing but SELECT and carries &#96;default&#95;transaction&#95;read&#95;only = on&#96;; the server ALTERs its password + statement&#95;timeout at startup from the two keys below, so the secret never lives in a migration file and can be rotated with &#96;histmersion config reload&#96;. If the application role may not ALTER ROLE, the server logs an error and falls back to the application DataSource — the statement check and the read-only transaction still apply, but the role layer does not, so grant it or run the ALTER by hand. |
| <code>histmersion.runtime.converter-port</code> | Number | <code>HISTMERSION&#95;CONVERTER&#95;PORT</code> | <code>8100</code> | SetOnce(BundledRuntime) |  |
| <code>histmersion.runtime.data-dir</code> | Text | <code>HISTMERSION&#95;DATA&#95;DIR</code> | <code>""</code> | SetOnce(BundledRuntime) | cluster, logs, backups; "" = ~/Library/Application Support/Histmersion (macOS) or $XDG&#95;DATA&#95;HOME/histmersion (Linux) |
| <code>histmersion.runtime.enabled</code> | Flag | <code>HISTMERSION&#95;RUNTIME</code> | <code>false</code> | SetOnce(BundledRuntime) |  |
| <code>histmersion.runtime.home</code> | Text | <code>HISTMERSION&#95;HOME</code> | <code>""</code> | SetOnce(BundledRuntime) | bundle root (pg/, converter/); "" = the dir above bin/ |
| <code>histmersion.runtime.pg-port</code> | Number | <code>HISTMERSION&#95;PG&#95;PORT</code> | <code>5433</code> | SetOnce(BundledRuntime) | loopback only; not 5432, so a system Postgres can coexist |
| <code>histmersion.runtime.postgres.effective-cache-size</code> | Text | <code>HISTMERSION&#95;PG&#95;EFFECTIVE&#95;CACHE&#95;SIZE</code> | <code>"auto"</code> | SetOnce(BundledRuntime) | "auto" = RAM/2, at least 512MB (a planner estimate, allocates nothing) |
| <code>histmersion.runtime.postgres.maintenance-work-mem</code> | Text | <code>HISTMERSION&#95;PG&#95;MAINTENANCE&#95;WORK&#95;MEM</code> | <code>"64MB"</code> | SetOnce(BundledRuntime) | per VACUUM / CREATE INDEX (Postgres' default); "auto" = RAM/32, 64MB…1GB |
| <code>histmersion.runtime.postgres.max-connections</code> | Number | <code>HISTMERSION&#95;PG&#95;MAX&#95;CONNECTIONS</code> | <code>100</code> | SetOnce(BundledRuntime) | Postgres' default; db.pool.max must fit: 2 × (pool + query pool) + 5 kept free |
| <code>histmersion.runtime.postgres.shared-buffers</code> | Text | <code>HISTMERSION&#95;PG&#95;SHARED&#95;BUFFERS</code> | <code>"auto"</code> | SetOnce(BundledRuntime) | "auto" = RAM/16, 128MB…2GB: the gazetteer's hot pages stay in Postgres |
| <code>histmersion.runtime.postgres.start-seconds</code> | Number | <code>HISTMERSION&#95;PG&#95;START&#95;SECONDS</code> | <code>300</code> | SetOnce(BundledRuntime) | how long the bundled cluster may take to accept connections at start |
| <code>histmersion.runtime.postgres.stop-seconds</code> | Number | <code>HISTMERSION&#95;PG&#95;STOP&#95;SECONDS</code> | <code>60</code> | SetOnce(BundledRuntime) | how long a fast stop may take before the cluster is stopped immediately |
| <code>histmersion.runtime.postgres.work-mem</code> | Text | <code>HISTMERSION&#95;PG&#95;WORK&#95;MEM</code> | <code>"16MB"</code> | SetOnce(BundledRuntime) | per sort/hash, per query node; "auto" = 16MB |
| <code>histmersion.server.host</code> | Items | <code>HISTMERSION&#95;BIND</code> | <code>&#91;"127.0.0.1"&#93;</code> | SetOnce(Listener) | Every address the server listens on (at least one); each is reachable from beyond loopback only as auth.&#42; allows. Loopback plus a tailnet address, e.g. &#91;"127.0.0.1", "100.101.102.103"&#93;, is reachable from the tailnet but not from the LAN. HISTMERSION&#95;BIND lists them comma-separated ("127.0.0.1,100.101.102.103"), and a config file may too: host = "127.0.0.1" and host = "127.0.0.1,100.101.102.103" are lists of one and of two. A wildcard ("0.0.0.0" or "::", each reached from IPv4 and IPv6) must be the only address listed, and no address may be listed twice ("::1" and "&#91;::1&#93;" are one). |
| <code>histmersion.server.port</code> | Number | <code>HISTMERSION&#95;PORT</code> | <code>8000</code> | SetOnce(Listener) |  |
| <code>histmersion.server.public-url</code> | Text | <code>HISTMERSION&#95;PUBLIC&#95;URL</code> | <code>"http://localhost:8000"</code> | Rebuilt | how clients reach the server (absolute asset URLs in MCP output) |
| <code>histmersion.server.request-timeout-seconds</code> | Number | <code>HISTMERSION&#95;REQUEST&#95;TIMEOUT</code> | <code>1800</code> | SetOnce(RequestTimeout) | one HTTP request end to end; must cover a pg&#95;dump/restore (backups.timeout-seconds) |
| <code>histmersion.server.restart-exit-code</code> | Number | <code>HISTMERSION&#95;RESTART&#95;EXIT&#95;CODE</code> | <code>75</code> | Rebuilt | the exit code a restart asked for in Settings ends the server with; the service that runs it (the LaunchAgent, the systemd unit) starts it again on a non-zero exit. Offered only under such a service |
| <code>histmersion.server.shutdown-grace-seconds</code> | Number | <code>HISTMERSION&#95;SHUTDOWN&#95;GRACE</code> | <code>10</code> | SetOnce(ShutdownGrace) | on stop, how long open connections may stay before they are closed; an IDLE keep-alive one counts too. 0 = close at once |
| <code>histmersion.server.source-url</code> | Text | <code>HISTMERSION&#95;SOURCE&#95;URL</code> | <code>"https://github.com/histmersion/histmersion"</code> | Rebuilt | the program's source, linked from About at the running commit (AGPL s.13): a changed version points at its own |
| <code>histmersion.setup.completed</code> | Flag | <code>HISTMERSION&#95;SETUP&#95;COMPLETED</code> | <code>false</code> | Rebuilt |  |
| <code>histmersion.storage.low-free-gb</code> | Number | <code>HISTMERSION&#95;STORAGE&#95;LOW&#95;FREE&#95;GB</code> | <code>10</code> | Rebuilt | below this much free space, About names the biggest consumers and how to shrink them |
| <code>histmersion.storage.max-entries</code> | Number | <code>HISTMERSION&#95;STORAGE&#95;MAX&#95;ENTRIES</code> | <code>500000</code> | Rebuilt | …or after this many files and directories |
| <code>histmersion.storage.max-millis</code> | Number | <code>HISTMERSION&#95;STORAGE&#95;MAX&#95;MILLIS</code> | <code>5000</code> | Rebuilt | one measurement stops walking after this long ("at least" sizes) |
| <code>histmersion.storage.top-tables</code> | Number | <code>HISTMERSION&#95;STORAGE&#95;TOP&#95;TABLES</code> | <code>5</code> | Rebuilt | the database's largest tables listed (0 = none) |
| <code>histmersion.storage.ttl-seconds</code> | Number | <code>HISTMERSION&#95;STORAGE&#95;TTL&#95;SECONDS</code> | <code>60</code> | Rebuilt | a measurement is reused this long; About never walks the disk itself |
| <code>histmersion.storage.wait-millis</code> | Number | <code>HISTMERSION&#95;STORAGE&#95;WAIT&#95;MILLIS</code> | <code>1500</code> | Rebuilt | a request waits this long for a measurement under way, then says "measuring…" |
| <code>histmersion.ui.base-map-source</code> | Text | <code>HISTMERSION&#95;UI&#95;BASE&#95;MAP&#95;SOURCE</code> | <code>"auto"</code> | Rebuilt | which base maps the page offers (docs/user-guide/how-to/offline.md): "local" = only the maps drawn from this server's own extracts (&#96;histmersion basemap fetch&#96;), and the page asks no other host for anything; "online" = also the online raster maps above (&#96;tiles&#96;, with Muted and Dark), the online Standard first; "auto" = local once the stored extract can draw one of the two vector styles whole (Physical: any download; Readable needs &#96;histmersion basemap fetch --layer vector --keep-all&#96;), else online |
| <code>histmersion.ui.counters-poll-seconds</code> | Number | <code>HISTMERSION&#95;UI&#95;COUNTERS&#95;POLL&#95;SECONDS</code> | <code>30</code> | Rebuilt | the toolbar's counts and "new" marks are re-read this often (and after the page's own changes) |
| <code>histmersion.ui.debounce.preview-ms</code> | Number |  | <code>60</code> | Rebuilt | a hovered suggestion's preview → the same reload |
| <code>histmersion.ui.debounce.reload-ms</code> | Number |  | <code>250</code> | Rebuilt | State change → /api/findings + /api/sources |
| <code>histmersion.ui.debounce.search-ms</code> | Number |  | <code>400</code> | Rebuilt | keystroke → State (search box, year boxes) |
| <code>histmersion.ui.debounce.suggest-ms</code> | Number |  | <code>150</code> | Rebuilt | keystroke → /api/facets |
| <code>histmersion.ui.docs-url</code> | Text | <code>HISTMERSION&#95;UI&#95;DOCS&#95;URL</code> | <code>"https://github.com/histmersion/histmersion/blob/master/docs/user-guide/"</code> | Rebuilt | The documentation the page links to (the base map's notice): the user guide's root |
| <code>histmersion.ui.doi-resolver</code> | Text | <code>HISTMERSION&#95;UI&#95;DOI&#95;RESOLVER</code> | <code>"https://doi.org/"</code> | Rebuilt | the address a source page's DOI link starts with, the DOI after it |
| <code>histmersion.ui.events.local-fade-seconds</code> | Number | <code>HISTMERSION&#95;UI&#95;EVENTS&#95;LOCAL&#95;FADE&#95;SECONDS</code> | <code>2.5</code> | Rebuilt | a LOCAL event (a battle) fades out over this many seconds of playback after its span ends |
| <code>histmersion.ui.events.map-limit</code> | Number | <code>HISTMERSION&#95;UI&#95;EVENTS&#95;MAP&#95;LIMIT</code> | <code>2000</code> | Rebuilt | most events /api/events/geo returns for one playback |
| <code>histmersion.ui.events.outline-tolerance-deg</code> | Number | <code>HISTMERSION&#95;UI&#95;EVENTS&#95;OUTLINE&#95;TOLERANCE&#95;DEG</code> | <code>0.02</code> | Rebuilt | a regional event's area outline is simplified to this (degrees) |
| <code>histmersion.ui.events.regional-fade-seconds</code> | Number | <code>HISTMERSION&#95;UI&#95;EVENTS&#95;REGIONAL&#95;FADE&#95;SECONDS</code> | <code>1</code> | Rebuilt | a REGIONAL one (an era, a migration): label and outline, the same |
| <code>histmersion.ui.facet-suggestions</code> | Number |  | <code>12</code> | Rebuilt | max rows in a chip autocomplete menu |
| <code>histmersion.ui.goals-board.depth-shown</code> | Number | <code>HISTMERSION&#95;UI&#95;GOALS&#95;BOARD&#95;DEPTH&#95;SHOWN</code> | <code>3</code> | Rebuilt | sub-goal levels shown open below a top-level goal; deeper ones fold |
| <code>histmersion.ui.goals-board.recent-days</code> | Number | <code>HISTMERSION&#95;UI&#95;GOALS&#95;BOARD&#95;RECENT&#95;DAYS</code> | <code>7</code> | Rebuilt | an article linked to a goal this many days ago or later counts as new |
| <code>histmersion.ui.job-poll-ms</code> | Number | <code>HISTMERSION&#95;UI&#95;JOB&#95;POLL&#95;MS</code> | <code>1000</code> | Rebuilt | a window following a job (a base-map download) asks for its progress this often |
| <code>histmersion.ui.map-start.label</code> | Text |  | <code>"Anatolia"</code> | Rebuilt | what the place is called, as Settings shows it |
| <code>histmersion.ui.map-start.lat</code> | Number |  | <code>37</code> | Rebuilt | the centre's latitude, degrees north |
| <code>histmersion.ui.map-start.lon</code> | Number |  | <code>30</code> | Rebuilt | the centre's longitude, degrees east |
| <code>histmersion.ui.map-start.mode</code> | Text | <code>HISTMERSION&#95;UI&#95;MAP&#95;START&#95;MODE</code> | <code>"last"</code> | Rebuilt |  |
| <code>histmersion.ui.map-start.zoom</code> | Number |  | <code>5</code> | Rebuilt | 2 shows a continent, 5 a country, 9 a city |
| <code>histmersion.ui.map-tiles.cache-mb</code> | Number | <code>HISTMERSION&#95;UI&#95;MAP&#95;TILES&#95;CACHE&#95;MB</code> | <code>64</code> | Rebuilt | tiles the server keeps (least recently asked for go first); a write to what a layer reads makes its kept tiles stale at once |
| <code>histmersion.ui.map-tiles.cell-px</code> | Number | <code>HISTMERSION&#95;UI&#95;MAP&#95;TILES&#95;CELL&#95;PX</code> | <code>32</code> | Rebuilt | a cell's side, in pixels of the tile drawn at its own zoom |
| <code>histmersion.ui.map-tiles.max-points</code> | Number | <code>HISTMERSION&#95;UI&#95;MAP&#95;TILES&#95;MAX&#95;POINTS</code> | <code>600</code> | Rebuilt | above this many items, a shallower tile counts them by cells (one feature a cell, with its count): a tile stays small |
| <code>histmersion.ui.map-tiles.max-zoom</code> | Number | <code>HISTMERSION&#95;UI&#95;MAP&#95;TILES&#95;MAX&#95;ZOOM</code> | <code>11</code> | Rebuilt | the deepest tile cut (the map's deepest view, tiles-max-zoom 12, is MapLibre's 11): there every item is a feature of its own |
| <code>histmersion.ui.map-tiles.playback-bucket-seconds</code> | Number | <code>HISTMERSION&#95;UI&#95;MAP&#95;TILES&#95;PLAYBACK&#95;BUCKET&#95;SECONDS</code> | <code>1</code> | Rebuilt | in playback the layers are drawn for the playhead's window widened to whole buckets of the years this many seconds of playback cover, so their tiles change once per bucket (cached for a replay) |
| <code>histmersion.ui.map-tiles.undated-kept-zoom</code> | Number | <code>HISTMERSION&#95;UI&#95;MAP&#95;TILES&#95;UNDATED&#95;KEPT&#95;ZOOM</code> | <code>7</code> | Rebuilt | the sites of no known date ("Also show sites with no known date": ~94 % of a gazetteer's sites) are counted by the cells of the tiles to this zoom ahead of time, recounted when they change: a world tile would otherwise count up to every one of them on each request. Deeper tiles count their own. |
| <code>histmersion.ui.marker-radius</code> | Number |  | <code>5</code> | Rebuilt | drawn radius of a finding dot, px; clustering joins dots whose centres are closer than 2 x this (they overlap) |
| <code>histmersion.ui.max-buckets</code> | Number | <code>HISTMERSION&#95;MAX&#95;BUCKETS</code> | <code>2000</code> | Rebuilt | most time buckets one /api/aggregate answer may contain; a window/size pair asking for more is a 400, not a 20-minute loop |
| <code>histmersion.ui.narrow-max-height-px</code> | Number | <code>HISTMERSION&#95;UI&#95;NARROW&#95;MAX&#95;HEIGHT&#95;PX</code> | <code>500</code> | Rebuilt | …and so it does on a TOUCH screen at or below this height: a phone held sideways |
| <code>histmersion.ui.narrow-max-width-px</code> | Number | <code>HISTMERSION&#95;UI&#95;NARROW&#95;MAX&#95;WIDTH&#95;PX</code> | <code>760</code> | Rebuilt | at or below this viewport width the web UI switches to its phone layout (map first, drawers) |
| <code>histmersion.ui.page-size</code> | Number |  | <code>20</code> | Rebuilt | sources listed in the sidebar per request |
| <code>histmersion.ui.page-width</code> | Text | <code>HISTMERSION&#95;UI&#95;PAGE&#95;WIDTH</code> | <code>"reading"</code> | Rebuilt | the text width of the /source and /article pages: "reading" (a measure for reading) or "wide" (the window's width); the pages' control writes it |
| <code>histmersion.ui.place-search-letters</code> | Number | <code>HISTMERSION&#95;UI&#95;PLACE&#95;SEARCH&#95;LETTERS</code> | <code>3</code> | Rebuilt | letters typed before the results' Places tab searches places |
| <code>histmersion.ui.published.max</code> | Number | <code>HISTMERSION&#95;UI&#95;PUBLISHED&#95;MAX</code> | <code>2026</code> | Rebuilt | the latest publication year it reaches |
| <code>histmersion.ui.published.min</code> | Number | <code>HISTMERSION&#95;UI&#95;PUBLISHED&#95;MIN</code> | <code>1850</code> | Rebuilt | the earliest publication year it reaches |
| <code>histmersion.ui.tablet-max-width-px</code> | Number | <code>HISTMERSION&#95;UI&#95;TABLET&#95;MAX&#95;WIDTH&#95;PX</code> | <code>1366</code> | Rebuilt | above the phone layout and at or below this width: the same map-first layout at tablet size (0: none) |
| <code>histmersion.ui.theme</code> | Text | <code>HISTMERSION&#95;UI&#95;THEME</code> | <code>"system"</code> | Rebuilt | the page's colours: "system" (the computer's light or dark setting), "light" or "dark"; the top bar's theme button writes it |
| <code>histmersion.ui.tiles</code> | Text | <code>HISTMERSION&#95;TILES</code> | <code>"https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"</code> | Rebuilt |  |
| <code>histmersion.ui.tiles-max-zoom</code> | Number |  | <code>12</code> | Rebuilt |  |
| <code>histmersion.ui.tiles-muted</code> | Text | <code>HISTMERSION&#95;TILES&#95;MUTED</code> | <code>"https://{s}.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png"</code> | Rebuilt | the online "Muted" base map's raster tiles |
| <code>histmersion.ui.tiles-tone</code> | Text | <code>HISTMERSION&#95;TILES&#95;TONE</code> | <code>"light"</code> | Rebuilt | "dark" when &#96;tiles&#96; is a dark map: place names then switch to light text on a dark halo (the "Dark" base map always does) |
| <code>histmersion.ui.time.default-from</code> | Number |  | <code>-3500</code> | Rebuilt |  |
| <code>histmersion.ui.time.default-to</code> | Number |  | <code>-500</code> | Rebuilt |  |
| <code>histmersion.ui.time.max</code> | Number |  | <code>2026</code> | Rebuilt |  |
| <code>histmersion.ui.time.min</code> | Number |  | <code>-12000</code> | Rebuilt |  |
| <code>histmersion.ui.tree-depth</code> | Number | <code>HISTMERSION&#95;TREE&#95;DEPTH</code> | <code>2</code> | Rebuilt | default nesting of /api/aggregate?by=… (plan §1.6; max 3) |
| <code>histmersion.ui.tree-samples</code> | Number | <code>HISTMERSION&#95;TREE&#95;SAMPLES</code> | <code>3</code> | Rebuilt | sample sources listed under a leaf of the tree (0-5) |
| <code>histmersion.ui.viewport-debounce-ms</code> | Number |  | <code>250</code> | Rebuilt | "only papers in view": delay after moveend/zoomend |

### Open configuration blocks

| prefix |
| --- |
| <code>histmersion.agents.providers.claude-code.env</code> |
| <code>histmersion.media.collections.per-collection</code> |
| <code>histmersion.people.roles</code> |
| <code>histmersion.plugin-host.approved-grants</code> |
| <code>histmersion.plugins</code> |

### Default access roles

| role | permissions |
| --- | --- |
| <code>anonymous</code> | <code>&#91;"instance.read"&#93;</code> |
| <code>owner</code> | <code>&#91;"&#42;"&#93;</code> |
| <code>reader</code> | <code>&#91;"instance.read","settings.read","library.read","catalogue.read"&#93;</code> |

<!-- END CONFIGURATION REFERENCE -->

The installed service reads only its own environment: the LaunchAgent's `EnvironmentVariables`
(macOS) or the unit's `Environment=` lines (Linux). `just install` fills in `HISTMERSION_CORPUS_DIR`,
`HISTMERSION_ACQUIRE_CONTACT_EMAIL` and any `HISTMERSION_AGENTS_*` it finds in its environment; add any
other key there and `just restart`. On macOS a re-install **keeps** every `HISTMERSION_*` entry (and
`ANTHROPIC_API_KEY`/`OPENAI_API_KEY`) of the installed plist, with the installer's environment
overriding it, resolves `claude`/`codex`/`opencode` to absolute paths from its own `PATH` when no
`HISTMERSION_AGENTS_*_COMMAND` names them (a LaunchAgent's `PATH` lacks `/opt/homebrew/bin`), and
prints what it kept, set, changed and dropped, with secret values masked. To drop a kept setting:
`plutil -remove EnvironmentVariables.<NAME> ~/Library/LaunchAgents/com.histmersion.server.plist`
before installing. A `.env` in the
repo (copy [`.env.example`](https://github.com/histmersion/histmersion/blob/master/.env.example)) is read by `just` only — the recipes and the install
scripts they run.
