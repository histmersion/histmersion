# 0038. Fetching runs as one chain, and each upstream's quirks are met in its own client

- Status: accepted
- Date: 2026-11-29

## Context

Sources, pictures, events and places come from upstream services Histmersion does not control: open-access indexes,
archive.org, museum APIs, Wikidata, gazetteer datasets, Calibre's database. They differ in protocol, year numbering,
licence marking and failure modes, and some of them changed under us.

## Decision

**The fetch chain** (`FetchChain`)
- The fetchers plugins register run as one chain until one finds a copy. A fetcher only knows how to ask its upstream;
  everything around it is decided once, for every fetcher alike:
  - the order: `histmersion.acquire.chain` as listed, then every other registered fetcher in registration order, so a
    newly installed plugin's fetcher runs without a config change;
  - the legal gate: a fetcher marked unauthorised runs only when `acquire.allow-unauthorised = true`, and never on the
    legal path (`fetchLegal`, a watcher's auto-ingest, an archive.org import), whatever that switch says;
  - the PDF check: a copy that calls itself a PDF and is not one is no copy;
  - one memo per fetch of one work, shared by every fetcher;
  - the log: every answer but a copy is logged with its reason, one line per fetcher
    (`acquire: <id>: no copy — <why>`); a refusal is not asked again; an exception is a miss.
- An Anubis page (OAPEN's file server runs one) is recognised by its own markers (the `anubis_challenge` script, its
  assets under `/.within.website/x/`) whatever the status (200 by default, 401/403 as configured); a file never starts
  with them, so a PDF is never read as one.
- Every request is HTTP/1.1. java.net.http negotiates HTTP/2 by ALPN, and some hosts that offer h2 then drop the
  stream: Europe PMC's www.ebi.ac.uk answered every h2 request with "EOF reached while reading" while HTTP/1.1 got a
  200. One download per request gains nothing from h2's multiplexing.

**Upstream quirks**
- archive.org's search index returns only identifiers reliably; each hit's title, creator and restriction come from
  `/metadata`, one call per hit.
- The Met's search is `/v1.1/search`: the Solr-backed `/v1/search` was retired on 2026-10-01 and answers 410. The Met's
  years are astronomical (`-1399` is 1400 BCE, as its "ca. 14th–13th century BCE" shows), so a year ≤ 0 is moved one
  back. The Wikidata query service compares astronomical years too; the catalogue's `from`/`to` are historical and are
  converted before the query.
- loc.gov answers automated clients with a 403 bot challenge: it is reported as such, never worked around.
- The Art Institute of Chicago's IIIF server caches and recommends 843 px wide images, the size asked for.
- `sqlite3 -json` prints nothing for an empty result, not `[]`: empty output is an empty list, in the Calibre plugin
  and in the CLI ("exhausted input", #967).
- The Retraction Watch refresh downloads about 30 MB and rewrites about 60 000 rows, far longer than one HTTP request:
  `POST` starts it and `GET` is polled until `running` is false.
- The CLI drives a reindex: the server re-chunks a bounded slice per call (a whole 89 MB corpus takes minutes, past the
  HTTP timeout), and the CLI follows the cursor until nothing is left.

**What is accepted from a collection**
- A picture is stored only under the licence its collection marks as open: the Art Institute's `is_public_domain`
  (CC0), Cleveland's `share_license_status = CC0`, the Met's `isPublicDomain` (CC0), the Smithsonian image media item's
  own `usage.access = CC0`; a Library of Congress map only when its rights advisory says "No known restrictions" and its
  date is no later than `max-year` (1928: US works published before 1929); an Open Context record by its own Creative
  Commons licence, read again from its media item. Anything else is refused.
- A picture a Pleiades place links is a Wikimedia Commons file, its licence read from Commons, never from Pleiades
  (whose CC BY covers its data, not what it links); a link to Flickr, a Commons category or another site is counted
  with the reason it is not taken.
- An Open Context record flagged as related to human remains, or whose subject is human remains, is never shown,
  whatever its licence.
- A Smithsonian date is a `freetext.date` entry labelled as the object's date, never an accession or collection date.

**Datasets read by the gazetteers**
- AWMC's `regional_names_linework.geojson` holds label-placement lines (MultiLineString), not polygons; its Pleiades ids
  match the features to sites with real geometry.
- ChronOntology periods map to places whose kind follows the period type, with the time span as their period.
- A Cliopatria feature is one time slice of a polity: each slice is its own place (`cliopatria_{slug}_{from}_{to}`)
  with its geometry and period, linked `part_of` a parent concept `cliopatria_{slug}` with no geometry. The parents come
  first in the answer, so the slices' relations find them.

The data licences and the attribution each source asks for are listed in `NOTICE`.

## Consequences

- A new fetcher is legal-gated, PDF-checked and logged without code of its own.
- A collection that changes its licence marking stops supplying pictures rather than supplying unlicensed ones.

## Code

`modules/plugin-host/.../pluginhost/` (`FetchChain`, `Challenge`, `SttpTransport`),
`modules/upstreams/.../upstreams/archiveorg/ArchiveOrg.scala`, `modules/plugins/media/.../media/` (`MetCollection`,
`ArtInstituteCollection`, `ClevelandCollection`, `LocCollection`, `OpenContext`, `PleiadesLinks`, `Smithsonian`),
`modules/plugins/events/.../events/WikidataCatalogue.scala`, `modules/plugins/gazetteers/.../gazetteers/` (`Awmc`,
`ChronOntology`, `Cliopatria`), `modules/plugins/calibre/.../calibre/Calibre.scala`, `modules/cli/.../cli/Calibre.scala`,
`modules/cli/.../cli/Cli.scala` (`reindexLoop`), `modules/api/.../api/library/RetractionsUpdate.scala`.
