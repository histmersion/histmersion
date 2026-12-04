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
- A server whose chain lacks an intermediate (it sends the leaf alone, or the leaf with a root that did not issue it)
  is completed the way browsers do: from the leaf up, each issuer the server did not send is downloaded from the
  certificate's Authority Information Access `caIssuers` link (DER, PEM or PKCS#7), taken only when it verifies the
  certificate's signature, at most four, cached per link; the walk stops at an issuer the trust store holds, and the
  completed chain goes to the same trust manager, so only a chain to a trusted root passes
  (`acquire.tls.fetch-missing-intermediates`, `IssuerFetchingTrust`). Measured 2026-12-04 on the five hosts of #176:
  www.hrpub.org, journals.ufs.ac.za, etnografia.kunstkamera.ru and ejournal.uinsgd.ac.id answer; www.ejournals.eu's
  chain ends at Certum Trusted Network CA, which the JDK does not hold (`acquire.tls.system-trust` covers it on macOS).
- Every request is HTTP/1.1. java.net.http negotiates HTTP/2 by ALPN, and some hosts that offer h2 then drop the
  stream: Europe PMC's www.ebi.ac.uk answered every h2 request with "EOF reached while reading" while HTTP/1.1 got a
  200. One download per request gains nothing from h2's multiplexing.
- A URL an index gives that does not parse is a miss for that URL (a malformed-URL problem, never retried), not an
  exception: an exception ends the whole fetcher, so one bad location used to hide every location after it (#176).
- A location that answers something other than a PDF is a miss that names it ("`<step>`'s answer at `<url>` is not a
  document — a web page, not a PDF"), and when no fetcher has a stronger answer (a copy, a refusal, no answer), the
  first such miss is the fetcher's answer instead of a bare "no copy": the attempt keeps where the copy probably is,
  for the To acquire list's link to it (#176).
- A location whose path names an image or other media file (`.jpg`, `.png`, `.tiff`, `.mp4`, …) is not asked for a
  PDF nor read as a landing page: OpenAlex's best location of a book chapter was once a scanned cover (#176).

**Repository APIs instead of pages**
- CORE's `downloadUrl` (`core.ac.uk/download/<id>.pdf`) sits behind a Cloudflare challenge for scripts. CORE's own "PDF
  download policy" says the `downloadUrl` is preferred and, where a user is blocked from it, to use
  `GET /v3/outputs/<id>/download` with the API key (and that harvesting around the API gets a key disabled). So the
  `core` step asks the `downloadUrl` first and, when that gives no PDF, the API endpoint for at most
  `acquire.core.api-downloads` of the work's outputs, each taken from the PDF-lookup budget. Without a key CORE
  answers that endpoint with a redirect back to the challenged host.
- CORE does not publish what a download costs. Its answers carry `X-RateLimit-Limit` and `X-RateLimit-Remaining`
  (recorded 2026-12-04 on `/search/works/` and on `/outputs/<id>/download`, a 404 and a redirect alike), so a download
  is reserved as a PDF lookup and then charged the drop of `Remaining` from the window CORE reported before it to the
  one its answer reports (`CoreQuota.Window.downloadCost`). The drop is read only when it can be the download's alone:
  every call before it was answered, no call was taken after it, the limit is the same, the answers are less than a
  minute apart, and `Remaining` fell (a key-less probe saw it rise between two answers one second apart: the window
  refills). Otherwise the PDF lookup stands.
- Zenodo and the other InvenioRDM repositories (`acquire.landing.invenio-repositories`: Knowledge Commons Works,
  `works.hcommons.org`, DOI prefix 10.17613) are read through their own REST API (`/api/records/<id>`, and
  `/api/records/<id>/files` for InvenioRDM), never through their landing pages: Knowledge Commons' DOI landing pages
  send a script round a single-sign-on redirect loop. OpenAlex names these records as `https://works.hcommons.org:<id>`
  (the id where a port goes), which is recognised as the record. A work's own DOI there is often the parent record
  (404); the version record that holds the file is another 10.17613 DOI among its locations. A record id always has a
  hyphen (`29rwf-qnx05`), which keeps a port number from being read as one.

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

`modules/plugin-host/.../pluginhost/` (`FetchChain`, `Challenge`, `SttpTransport`, `PolicyHttp`),
`modules/upstreams/.../upstreams/landing/` (`RepositoryLanding`, `InvenioRecord`),
`modules/plugins/fetchers/.../fetchers/OpenAccess.scala`,
`modules/upstreams/.../upstreams/archiveorg/ArchiveOrg.scala`, `modules/plugins/media/.../media/` (`MetCollection`,
`ArtInstituteCollection`, `ClevelandCollection`, `LocCollection`, `OpenContext`, `PleiadesLinks`, `Smithsonian`),
`modules/plugins/events/.../events/WikidataCatalogue.scala`, `modules/plugins/gazetteers/.../gazetteers/` (`Awmc`,
`ChronOntology`, `Cliopatria`), `modules/plugins/calibre/.../calibre/Calibre.scala`, `modules/cli/.../cli/Calibre.scala`,
`modules/cli/.../cli/Cli.scala` (`reindexLoop`), `modules/api/.../api/library/RetractionsUpdate.scala`.
