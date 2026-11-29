#!/usr/bin/env python3
"""Build the pinned gazetteer EXTRACTS (#1064) from GeoNames, Wikidata and Getty TGN (#1403).

    ./build.py geonames <allCountries.zip> <alternateNamesV2.zip> <out.ndjson.gz>
    ./build.py wikidata-fetch [<endpoint>] <out-dir>        # the SPARQL result files (TSV), see below
    ./build.py wikidata <dir of TSV results> <out.ndjson.gz> [--periodo <PeriodO d.json>]
    ./build.py tgn <TGN explicit.zip> <AAT explicit.zip> <out.ndjson.gz>   # Getty TGN, the N-Triples dumps
    ./build.py pin <extracts.json> <name> <file> [key=value …]   # record version, sha256, size, counts

    --bbox world|window|minLon,minLat,maxLon,maxLat   where places are kept (default: world)
    --langs all|window|en,de,…                        the languages names are kept in (default: all)
    --endpoint URL                                    the SPARQL endpoint (default: WD_ENDPOINT, QLever)
    --periodo FILE                                    a PeriodO dump: dates an item known only by its P2348

An output (and `pin`'s file) given as a bare file name is written to (read from) the directory the server
reads extracts from by default — `$XDG_CACHE_HOME/histmersion/gazetteer`, else
`~/.cache/histmersion/gazetteer` (`cache_dir`); `--out DIR` names another, and a path with a directory
part is used as given.

Each extract is Linked Places Format, ONE Feature PER LINE, gzip-compressed (`*.ndjson.gz`): the
server's gazetteer import job (`histmersion places load geonames|wikidata`) streams it line by line
and links every feature to the places already in the gazetteer by shared identifiers only — a
feature's own `@id` (a GeoNames or Wikidata URI) and its `links` (`exactMatch`/`closeMatch` to
`gn:`, `wd:`, `pl:` (Pleiades) and `tgn:` ids). Nothing is linked by coordinates.

The output is DETERMINISTIC: features sorted by id, names sorted, keys sorted, gzip with no
timestamp — the same input gives the same bytes, so `extracts.json` can pin a sha256. GeoNames
publishes only the current day's dump and Wikidata changes by the minute, so the pin is on OUR
extract, never on an upstream URL. Nothing here touches a database or the network except
`wikidata-fetch`. Stdlib only.

The extracts cover the whole world, with names in every language, by default; `--bbox` and `--langs`
cut a regional one for a small install (`--bbox window --langs window` is the Europe-to-Central-Asia
extract pinned until 2026-10-27). What is kept is cut by KIND, never by place: the feature kinds that
name historical geography; see db/gazetteer/README.md for the measured volumes behind each filter.
"""
import csv, gzip, hashlib, http.client, io, json, os, re, sys, time, urllib.error, urllib.parse, urllib.request, zipfile

csv.field_size_limit(10 ** 7)

WORLD = (-180.0, -90.0, 180.0, 90.0)
WINDOW = (-25.0, 5.0, 100.0, 72.0)

CORPUS_LANGS = ["en", "de", "fr", "it", "es", "pl"]
ANCIENT_LANGS = ["grc", "la", "akk", "hit", "sux", "uga", "phn", "arc", "syc", "egy", "cop", "peo", "pal",
                 "xcl", "sa", "pi", "ota", "got", "non", "ang", "gmy", "elx", "xld", "xlu", "hbo", "he",
                 "lzh", "och", "ltc", "ojp", "okm", "oko", "kaw", "omy", "xct", "cmg", "otk", "sog", "kho",
                 "txb", "xto", "pra", "pka", "oty", "omx", "obr", "gez", "xmr", "nci", "emy", "qwc"]
WINDOW_MODERN_LANGS = ["el", "tr", "ar", "fa", "ru", "uk", "be", "hy", "ka", "az", "ku", "ckb", "bg", "sr", "mk",
                       "hr", "bs", "sl", "sq", "ro", "hu", "cs", "sk", "lt", "lv", "et", "fi", "sv", "no", "da",
                       "nl", "pt", "ca", "ga", "cy", "kk", "uz", "ky", "tk", "tg", "ps", "ur", "hi", "ne", "bn",
                       "pa", "mt", "am", "ber"]
WINDOW_LANGS = frozenset(CORPUS_LANGS + ANCIENT_LANGS + WINDOW_MODERN_LANGS)
HISTORICAL_LANGS = frozenset(ANCIENT_LANGS)
WORLD_MODERN_LANGS = ["zh", "ja", "ko", "vi", "th", "lo", "km", "my", "id", "ms", "jv", "tl", "mn", "bo", "dz",
                      "si", "ta", "te", "kn", "ml", "mr", "gu", "or", "as", "sd", "dv", "sw", "ha", "yo", "ig",
                      "zu", "xh", "af", "so", "om", "ti", "mg", "rw", "ln", "wo", "ff", "qu", "ay", "gn", "nah",
                      "ht", "mi", "haw", "sm", "to", "fj", "iu", "kl", "ug", "tt", "ba", "sah", "eo", "is",
                      "fo", "gl", "eu", "oc", "br", "lb", "fy", "yi", "ast", "hsb", "ia"]
TITLE_LANGS = ["en", "mul"] + CORPUS_LANGS[1:] + ANCIENT_LANGS + WINDOW_MODERN_LANGS + WORLD_MODERN_LANGS
DESCRIPTION_LANGS = frozenset(CORPUS_LANGS + WINDOW_MODERN_LANGS + WORLD_MODERN_LANGS + ANCIENT_LANGS)
NO_LANG = {"mul", "und", "zxx"}


class Scope:

    def __init__(self, bbox=WORLD, langs=None):
        self.bbox = tuple(float(x) for x in bbox)
        self.langs = None if langs is None else frozenset(langs)

    @property
    def world(self):
        return self.bbox == WORLD

    def contains(self, lon, lat):
        b = self.bbox
        return b[0] <= lon <= b[2] and b[1] <= lat <= b[3]

    def lang(self, code):
        code = (code or "").strip()
        if not code or code in NO_LANG:
            return ""
        if self.langs is None or code in self.langs:
            return code
        return None

    def describe(self):
        where = "world" if self.world else ",".join(f"{x:g}" for x in self.bbox)
        return {"bbox": where, "langs": "all" if self.langs is None else len(self.langs)}


DEFAULT_SCOPE = Scope()


def parse_bbox(s):
    s = (s or "").strip().lower()
    if s in ("", "world"):
        return WORLD
    if s == "window":
        return WINDOW
    parts = [float(x) for x in s.split(",")]
    if len(parts) != 4 or not (parts[0] < parts[2] and parts[1] < parts[3]):
        raise ValueError(f"--bbox '{s}' is not minLon,minLat,maxLon,maxLat (west < east, south < north)")
    if parts[0] < -180 or parts[2] > 180 or parts[1] < -90 or parts[3] > 90:
        raise ValueError(f"--bbox '{s}' is outside the world")
    return tuple(parts)


def parse_langs(s):
    s = (s or "").strip()
    if s.lower() in ("", "all"):
        return None
    if s.lower() == "window":
        return WINDOW_LANGS
    return frozenset(x.strip() for x in s.split(",") if x.strip())


GEONAMES_SOURCE = "GeoNames (geonames.org), CC BY 4.0"
WIKIDATA_SOURCE = "Wikidata (wikidata.org), CC0"


def r5(x):
    return round(float(x), 5)


def year_of(s):
    s = (s or "").strip()
    m = re.match(r"^(-?)(\d{1,4})(\d{2})?(\d{2})?$", s)
    if not m:
        return None
    return int(m.group(1) + m.group(2)) if len(m.group(2)) <= 4 else None


def when(start, end):
    span = {}
    if start is not None:
        span["start"] = {"in": str(start)}
    if end is not None:
        span["end"] = {"in": str(end)}
    return {"timespans": [span]} if span else None


def name_obj(toponym, lang="", span=None, historic=False):
    n = {"toponym": toponym}
    if lang:
        n["lang"] = lang
    if span:
        n["when"] = span
    if historic:
        n["historic"] = True
    return n


def dedup_names(names):
    seen, out = set(), []
    for n in names:
        t = n["toponym"].strip()
        if not t:
            continue
        n["toponym"] = t
        k = (t, n.get("lang", ""), json.dumps(n.get("when"), sort_keys=True))
        if k in seen:
            continue
        seen.add(k)
        out.append(n)
    return sorted(out, key=lambda n: (n["toponym"].lower(), n["toponym"], n.get("lang", ""),
                                      json.dumps(n.get("when"), sort_keys=True)))


def dump_line(feature):
    return json.dumps(feature, ensure_ascii=False, sort_keys=True, separators=(",", ":")) + "\n"


def write_ndjson_gz(path, features):
    n = 0
    with open(path, "wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0, compresslevel=9) as gz:
            for f in features:
                gz.write(dump_line(f).encode("utf-8"))
                n += 1
    return n


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


GN_SPOTS = {"ANS", "RUIN", "HSTS", "CSTL", "FT", "PYR", "PYRS", "TMPL", "TMB", "MSTY", "SHRN", "RLG", "CTRR",
            "HERM", "CH", "MSQE", "SYG", "PGDA", "MNMT", "WALLA", "BUR", "CAVE", "BDGQ"}
GN_ORDINARY_P = {"PPL", "PPLL", "PPLF", "PPLS", "STLMT"}
GN_SKIP_A = {"ADMS", "ZN", "ZNB"}
GN_PSEUDO_LANGS = {"link", "post", "iata", "icao", "faac", "abbr", "phon", "unlc", "tcid", "wkdt", "fr_1793", "lauc"}


def gn_kind(fclass, fcode):
    if fclass == "A":
        return "polity" if fcode.startswith("PCL") else "region"
    if fclass == "L":
        return "region"
    return "site"


def gn_candidate(fclass, fcode):
    if fclass == "P":
        return fcode != "PPLX"
    if fclass == "A":
        return fcode not in GN_SKIP_A
    if fclass == "S":
        return fcode in GN_SPOTS
    if fclass == "L":
        return fcode == "RGNH"
    return False


def gn_rows(all_zip):
    with zipfile.ZipFile(all_zip) as z:
        with z.open("allCountries.txt") as fh:
            for line in io.TextIOWrapper(fh, encoding="utf-8"):
                c = line.rstrip("\n").split("\t")
                if len(c) < 19:
                    continue
                yield c


def gn_alternate_names(alt_zip, wanted, scope=DEFAULT_SCOPE):
    names, wd = {}, {}
    with zipfile.ZipFile(alt_zip) as z:
        with z.open("alternateNamesV2.txt") as fh:
            for line in io.TextIOWrapper(fh, encoding="utf-8"):
                c = line.rstrip("\n").split("\t")
                if len(c) < 4:
                    continue
                gid = int(c[1])
                if gid not in wanted:
                    continue
                lang, nm = c[2].strip(), c[3].strip()
                if lang == "wkdt":
                    if re.match(r"^Q\d+$", nm):
                        wd.setdefault(gid, set()).add(nm)
                    continue
                if lang in GN_PSEUDO_LANGS or not nm:
                    continue
                lang = scope.lang(lang)
                if lang is None:
                    continue
                colloquial = len(c) > 6 and c[6] == "1"
                if colloquial:
                    continue
                historic = len(c) > 7 and c[7] == "1"
                span = when(year_of(c[8]) if len(c) > 8 else None, year_of(c[9]) if len(c) > 9 else None)
                names.setdefault(gid, []).append(name_obj(nm, lang, span, historic))
    return names, wd


def gn_keep(fcode, population, names, wd):
    if fcode not in GN_ORDINARY_P:
        return True
    if population > 0 or wd:
        return True
    return any(n.get("historic") or n.get("when") or n.get("lang") in HISTORICAL_LANGS for n in names)


def geonames(all_zip, alt_zip, out, scope=DEFAULT_SCOPE):
    stats = {"scope": scope.describe(), "rows": 0, "window": 0, "candidates": 0, "kept": 0, "names": 0, "links": 0}
    wanted = set()
    for c in gn_rows(all_zip):
        stats["rows"] += 1
        lat, lon = float(c[4]), float(c[5])
        if not scope.contains(lon, lat):
            continue
        stats["window"] += 1
        if gn_candidate(c[6], c[7]):
            wanted.add(int(c[0]))
    stats["candidates"] = len(wanted)
    names, wd = gn_alternate_names(alt_zip, wanted, scope)

    def features():
        rows = []
        for c in gn_rows(all_zip):
            gid = int(c[0])
            if gid not in wanted:
                continue
            population = int(c[14] or 0)
            ns = names.get(gid, [])
            if not gn_keep(c[7], population, ns, wd.get(gid)):
                continue
            rows.append((gid, c, population))
        rows.sort(key=lambda r: r[0])
        for gid, c, population in rows:
            yield gn_feature(gid, c, population, names.get(gid, []), wd.get(gid, set()), stats)

    stats["kept"] = write_ndjson_gz(out, features())
    return stats


def gn_feature(gid, c, population, alt, wd, stats):
    name, ascii_name, fclass, fcode, cc = c[1].strip(), c[2].strip(), c[6], c[7], c[8]
    props = {"title": name, "kind": gn_kind(fclass, fcode), "source": GEONAMES_SOURCE,
             "fcode": f"{fclass}.{fcode}", "modern": True}
    if cc:
        props["ccodes"] = [cc]
    if population > 0:
        props["population"] = population
    ns = [name_obj(name)] + ([name_obj(ascii_name)] if ascii_name and ascii_name != name else []) + list(alt)
    ns = dedup_names(ns)
    links = [{"type": "exactMatch", "identifier": f"wd:{q}"} for q in sorted(wd, key=lambda q: int(q[1:]))]
    stats["names"] += len(ns)
    stats["links"] += len(links)
    f = {"@id": f"https://sws.geonames.org/{gid}/", "type": "Feature", "properties": props,
         "types": [{"identifier": f"geonames:{fclass}.{fcode}", "label": fcode}],
         "geometry": {"type": "Point", "coordinates": [r5(c[5]), r5(c[4])]},
         "names": ns}
    if links:
        f["links"] = links
    return f


WD_ENDPOINT = "https://qlever.dev/api/wikidata"

WD_ROOTS = [
    ("Q3024240", "polity"),
    ("Q1620908", "region"),
    ("Q19953632", "region"),
    ("Q15661340", "site"),
    ("Q148837", "site"),
    ("Q839954", "site"),
    ("Q23413", "site"),
    ("Q1785071", "site"),
    ("Q57821", "site"),
    ("Q16748868", "site"),
    ("Q82117", "site"),
    ("Q91312", "site"),
    ("Q12518", "site"),
    ("Q44613", "site"),
    ("Q108325", "site"),
    ("Q16970", "site"),
    ("Q32815", "site"),
    ("Q34627", "site"),
    ("Q474", "site"),
    ("Q12280", "site"),
    ("Q486972", "site"),
]
WD_SETTLEMENT = "Q486972"
WD_HERITAGE = "P1435"
WD_TIMES = ["P571", "P576", "P580", "P582"]
WD_IDS = ["P1566", "P1584", "P1667"]
WD_REGISTERS = [
    "P13741",
    "P2186",
    "P9951",
    "P8218",
    "P8068",
    "P1936",
]

PREFIXES = """PREFIX wd: <http://www.wikidata.org/entity/>
PREFIX wdt: <http://www.wikidata.org/prop/direct/>
PREFIX p: <http://www.wikidata.org/prop/>
PREFIX ps: <http://www.wikidata.org/prop/statement/>
PREFIX pq: <http://www.wikidata.org/prop/qualifier/>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
PREFIX geof: <http://www.opengis.net/def/function/geosparql/>
PREFIX psv: <http://www.wikidata.org/prop/statement/value/>
PREFIX wikibase: <http://wikiba.se/ontology#>
PREFIX schema: <http://schema.org/>
"""


_WD_LONLAT = "BIND(geof:longitude(?c) AS ?lon) BIND(geof:latitude(?c) AS ?lat)"
ITEM_LABEL_LANGS = frozenset({"en", "mul"})


def wd_scope(scope=DEFAULT_SCOPE, band=None):
    roots = " ".join(f"wd:{q}" for q, _ in WD_ROOTS)
    where = (f"{{ VALUES ?root {{ {roots} }} ?item wdt:P31/wdt:P279* ?root . }} UNION "
             f"{{ ?item wdt:{WD_HERITAGE} ?designation . }} ?item wdt:P625 ?c .")
    area = band or (None if scope.world else scope.bbox)
    if area is None:
        return where
    east = "<=" if area[2] >= scope.bbox[2] else "<"
    north = "<=" if area[3] >= scope.bbox[3] else "<"
    return (f"{where} {_WD_LONLAT} "
            f"FILTER(?lon >= {area[0]:g} && ?lon {east} {area[2]:g} && ?lat >= {area[1]:g} && ?lat {north} {area[3]:g})")


def split_band(area):
    w, s, e, n = area
    if e - w >= n - s:
        mid = float(f"{(w + e) / 2:g}")
        return [(w, s, mid, n), (mid, s, e, n)]
    mid = float(f"{(s + n) / 2:g}")
    return [(w, s, e, mid), (w, mid, e, n)]


def _lang_filter(var, langs):
    if langs is None:
        return ""
    quoted = ", ".join(f'"{l}"' for l in sorted(langs))
    return f" FILTER(LANG(?{var}) IN ({quoted}))"


def wd_queries(scope=DEFAULT_SCOPE, band=None):
    core = wd_scope(scope, band)
    s = f"{{ SELECT DISTINCT ?item WHERE {{ {core} }} }}"
    names = lambda var: _lang_filter(var, scope.langs)  # noqa: E731
    stmt = lambda prop: f"{{ SELECT ?item ?st WHERE {{ {s} ?item p:{prop} ?st . }} }}"  # noqa: E731
    return {
        "core": f"SELECT DISTINCT ?item ?root ?lon ?lat WHERE {{ {core if _WD_LONLAT in core else core + ' ' + _WD_LONLAT} }}",
        "labels": f"SELECT DISTINCT ?item ?name WHERE {{ {s} ?item rdfs:label ?name .{names('name')} }}",
        "aliases": f"SELECT DISTINCT ?item ?name WHERE {{ {s} ?item skos:altLabel ?name .{names('name')} }}",
        **{f"time_{p}": f"SELECT DISTINCT ?item ?t ?prec ?rank WHERE {{ {stmt(p)} ?st psv:{p} ?v ; "
                        f"wikibase:rank ?rank . ?v wikibase:timeValue ?t ; wikibase:timePrecision ?prec . }}"
           for p in WD_TIMES},
        **{f"id_{p}": f"SELECT DISTINCT ?item ?v WHERE {{ {s} ?item wdt:{p} ?v . }}" for p in WD_IDS},
        "p31": f"SELECT DISTINCT ?item ?v WHERE {{ {s} ?item wdt:P31 ?v . }}",
        "country": f"SELECT DISTINCT ?item ?v WHERE {{ {s} ?item wdt:P17 ?v . }}",
        "heritage": f"SELECT DISTINCT ?item ?v ?rank ?start ?end WHERE {{ {stmt(WD_HERITAGE)} "
                    f"?st ps:{WD_HERITAGE} ?v ; wikibase:rank ?rank . OPTIONAL {{ ?st pq:P580 ?start }} "
                    f"OPTIONAL {{ ?st pq:P582 ?end }} }}",
        "heritage_labels": f"SELECT DISTINCT ?v ?name WHERE {{ {s} ?item wdt:{WD_HERITAGE} ?v . ?v rdfs:label ?name ."
                           f"{_lang_filter('name', ITEM_LABEL_LANGS)} }}",
        "period": f"SELECT DISTINCT ?item ?v WHERE {{ {s} ?item wdt:P2348 ?v . }}",
        "period_labels": f"SELECT DISTINCT ?v ?name WHERE {{ {s} ?item wdt:P2348 ?v . ?v rdfs:label ?name ."
                         f"{_lang_filter('name', ITEM_LABEL_LANGS)} }}",
        **{f"reg_{p}": f"SELECT DISTINCT ?item ?v WHERE {{ {s} ?item wdt:{p} ?v . }}" for p in WD_REGISTERS},
        "official": f"SELECT DISTINCT ?item ?name ?start ?end WHERE {{ {stmt('P1448')} ?st ps:P1448 ?name . "
                    f"OPTIONAL {{ ?st pq:P580 ?start }} OPTIONAL {{ ?st pq:P582 ?end }} }}",
        "native": f"SELECT DISTINCT ?item ?name WHERE {{ {s} ?item wdt:P1705 ?name . }}",
        "descriptions": f"SELECT DISTINCT ?item ?d WHERE {{ {s} ?item schema:description ?d ."
                        f"{_lang_filter('d', scope.langs if scope.langs is not None else (DESCRIPTION_LANGS if scope.world else None))} }}",
    }


WD_PAGE = 250_000
WD_MIN_PAGE = 5_000
WD_RETRIES = 8
WD_MIN_BAND = 0.5
_TIMEOUT = re.compile(r"time[ds]?[ -]?out|timed out|cancel+ed", re.I)
_TOO_BIG = re.compile(r"tried to allocate|out of memory|memory limit", re.I)


class QueryTimeout(RuntimeError):
    pass


class HttpFailure(Exception):
    def __init__(self, code, detail="", retry_after=None):
        super().__init__(f"HTTP {code}: {detail}")
        self.code, self.detail, self.retry_after = code, detail, retry_after


def classify(code, detail):
    if code in (429, 503, 504) and _TIMEOUT.search(detail or ""):
        return "timeout"
    if code in (500, 503) and _TOO_BIG.search(detail or ""):
        return "timeout"
    if code in (429, 502, 503):
        return "busy"
    return "fatal"


_EXPORT_ERROR = b"An error has occurred while exporting the query result"


def export_failure(data):
    i = data.rfind(_EXPORT_ERROR)
    if i < 0:
        return None
    tail = data[i:].decode("utf-8", "replace")
    return tail.rsplit("The error message was:", 1)[-1].strip() or "an error while exporting the result"


_SELECT = re.compile(r"^\s*SELECT\s+(?:DISTINCT\s+)?(.*?)\s+WHERE\b", re.I | re.S)


def paged(query, limit, offset):
    m = _SELECT.match(query)
    if not m:
        raise ValueError("not a SELECT … WHERE query")
    order = " ".join(v for v in m.group(1).split() if v.startswith("?"))
    return f"{query} ORDER BY {order} LIMIT {limit} OFFSET {offset}"


def fetch_query(query, post, out, sleep=time.sleep, page=None, first_page=WD_PAGE, min_page=WD_MIN_PAGE,
                retries=WD_RETRIES, log=lambda msg: print(msg, file=sys.stderr), pages=True):
    offset, attempts, done, header = 0, 0, 0, None
    while True:
        text = query if page is None else paged(query, page, offset)
        try:
            data = post(text)
            broken = export_failure(data)
            if broken is not None:
                raise HttpFailure(504 if _TIMEOUT.search(broken) else 500, f"result cut off: {broken}")
        except HttpFailure as e:
            kind = classify(e.code, e.detail)
            attempts += 1
            if kind == "fatal" or attempts > retries:
                raise RuntimeError(f"HTTP {e.code} after {attempts} attempt(s): {e.detail}") from e
            if kind == "timeout":
                if not pages:
                    raise QueryTimeout(e.detail) from e
                smaller = first_page if page is None else page // 2
                if smaller < min_page:
                    raise RuntimeError(f"timed out at a page of {page} rows (minimum {min_page}): {e.detail}") from e
                log(f"  timed out ({'whole' if page is None else f'{page} rows'}), asking in pages of {smaller}")
                page = smaller
                continue
            wait = int(e.retry_after or 0) if str(e.retry_after or "").isdigit() else 0
            wait = wait or 60 * attempts
            log(f"  HTTP {e.code}, waiting {wait}s")
            sleep(wait)
            continue
        attempts, done = 0, done + 1
        if page is None:
            out.write(data)
            return done
        lines = data.decode("utf-8").splitlines(keepends=True)
        if not lines:
            return done
        if header is None:
            header = lines[0]
            out.write(header.encode("utf-8"))
        rows = lines[1:]
        out.write("".join(rows).encode("utf-8"))
        if len(rows) < page:
            return done
        offset += page


def fetch_banded(name, scope, post, out, sleep=time.sleep, retries=WD_RETRIES, min_band=WD_MIN_BAND,
                 log=lambda msg: print(msg, file=sys.stderr)):
    header, asked, todo = None, 0, [None]
    while todo:
        band = todo.pop(0)
        area = band or scope.bbox
        small = area[2] - area[0] < min_band and area[3] - area[1] < min_band
        buf = io.BytesIO()
        try:
            asked += fetch_query(wd_queries(scope, band)[name], post, buf, sleep=sleep, retries=retries, log=log,
                                 pages=small)
        except QueryTimeout:
            halves = split_band(area)
            log(f"  timed out on {','.join(f'{x:g}' for x in area)}: asking for each half")
            todo[0:0] = halves
            continue
        head, _, rows = buf.getvalue().partition(b"\n")
        if header is None:
            header = head
            out.write(head + b"\n")
        if rows and not rows.endswith(b"\n"):
            rows += b"\n"
        out.write(rows)
    return asked


def read_body(r):
    try:
        return r.read()
    except (http.client.IncompleteRead, ConnectionResetError) as e:
        raise HttpFailure(504, f"result cut off: the connection closed while the result was exported (timed out): {e!r}"[:300]) from e


def urllib_post(endpoint, user_agent, timeout=3600):
    def post(query):
        body = urllib.parse.urlencode({"query": PREFIXES + query}).encode()
        req = urllib.request.Request(endpoint, data=body, method="POST", headers={
            "User-Agent": user_agent, "Accept": "text/tab-separated-values",
            "Content-Type": "application/x-www-form-urlencoded"})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return read_body(r)
        except urllib.error.HTTPError as e:
            raise HttpFailure(e.code, e.read()[:300].decode("utf-8", "replace"), e.headers.get("Retry-After")) from e
    return post


def wikidata_fetch(endpoint, out_dir, user_agent="Histmersion/0.1 (gazetteer import)", pause=5.0,
                   retries=WD_RETRIES, post=None, sleep=time.sleep, scope=DEFAULT_SCOPE):
    post = post or urllib_post(endpoint, user_agent)
    os.makedirs(out_dir, exist_ok=True)
    meta_path = os.path.join(out_dir, "fetch.json")
    meta = json.load(open(meta_path)) if os.path.exists(meta_path) else {}
    meta.update({"endpoint": endpoint, "files": meta.get("files", {}), "scope": scope.describe()})
    meta.setdefault("fetched", time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()))
    for name in wd_queries(scope):
        path = os.path.join(out_dir, f"{name}.tsv")
        if os.path.exists(path) and name in meta["files"]:
            continue
        try:
            with open(path + ".part", "wb") as fh:
                fetch_banded(name, scope, post, fh, sleep=sleep, retries=retries,
                             log=lambda msg, name=name: print(f"  {name}:{msg}", file=sys.stderr))
        except RuntimeError as e:
            raise RuntimeError(f"{name}: {e}") from e
        os.replace(path + ".part", path)
        meta["files"][name] = {"sha256": sha256(path), "bytes": os.path.getsize(path)}
        with open(meta_path, "w") as fh:
            json.dump(meta, fh, indent=2, sort_keys=True)
        print(f"  {name}: {meta['files'][name]['bytes']} bytes", file=sys.stderr)
        sleep(pause)
    try:
        with urllib.request.urlopen(urllib.request.Request(endpoint + "?cmd=stats",
                                    headers={"User-Agent": user_agent}), timeout=60) as r:
            meta["index"] = json.load(r).get("name-index")
    except Exception:  # noqa: BLE001 — informational only
        pass
    with open(meta_path, "w") as fh:
        json.dump(meta, fh, indent=2, sort_keys=True)
    return meta


_IRI = re.compile(r"^<http://www\.wikidata\.org/entity/(Q\d+)>$")
_LIT = re.compile(r'^"(.*)"(?:@([A-Za-z0-9-]+)|\^\^<[^>]+>)?$', re.S)


def tsv_rows(path):
    with open(path, encoding="utf-8") as fh:
        header = None
        for line in fh:
            cols = line.rstrip("\n").split("\t")
            if header is None:
                header = [h.lstrip("?") for h in cols]
                continue
            yield dict(zip(header, cols))


def qid(term):
    m = _IRI.match(term or "")
    return m.group(1) if m else None


def literal(term):
    m = _LIT.match(term or "")
    if not m:
        return (term or "").strip().strip('"'), ""
    return unescape(m.group(1)), (m.group(2) or "").lower()


_ESC = re.compile(r'\\(u[0-9A-Fa-f]{4}|U[0-9A-Fa-f]{8}|[tnr"\\\'])')
_ESC_CHARS = {"t": "\t", "n": "\n", "r": "\r", '"': '"', "\\": "\\", "'": "'"}


def unescape(s):
    return _ESC.sub(lambda m: chr(int(m.group(1)[1:], 16)) if m.group(1)[0] in "uU" else _ESC_CHARS[m.group(1)], s)


def wd_year(term):
    text, _ = literal(term)
    m = re.match(r"^([+-]?)(\d+)-", text.strip())
    if not m:
        return None
    iso = int(m.group(1) + m.group(2)) if m.group(1) == "-" else int(m.group(2))
    return iso - 1 if iso <= 0 else iso


def wd_range(year, precision):
    if year is None:
        return None
    if precision is None or precision >= 9:
        return (year, year)
    a = abs(year)
    if precision in (7, 6):
        unit = 100 if precision == 7 else 1000
        n = (a - 1) // unit + 1 if a > 0 else 1
        lo, hi = (n - 1) * unit + 1, n * unit
    else:
        unit = 10 ** (9 - precision)
        lo = (a // unit) * unit
        hi = lo + unit - 1
        lo = max(lo, 1)
    return (lo, hi) if year > 0 else (-hi, -lo)


def wd_precision(term):
    if not term:
        return None
    text, _ = literal(term)
    try:
        return int(text.strip())
    except ValueError:
        return None


WD_RANK_PREFERRED = "PreferredRank"
WD_RANK_DEPRECATED = "DeprecatedRank"


def wd_best(values):
    live = [(r, k) for r, k in values if WD_RANK_DEPRECATED not in k]
    pref = [r for r, k in live if WD_RANK_PREFERRED in k]
    return pref or [r for r, _ in live]


CENTURY_GAP_YEARS = 500
_CENTURY_EN = re.compile(r"\b(\d{1,2})(?:st|nd|rd|th)[- ]century\b", re.I)
_CENTURY_ROMAN = re.compile(r"\b(?:siglo|secolo|s\.)\s+([IVXL]+)\b|\b([IVXL]+)(?:e|ème)?\s+siècle\b|\b([IVXL]+)\.\s*Jahrhundert\b")
_ROMAN = {"I": 1, "V": 5, "X": 10, "L": 50}


def roman(s):
    total, prev = 0, 0
    for ch in reversed(s.upper()):
        v = _ROMAN.get(ch, 0)
        total = total - v if v < prev else total + v
        prev = max(prev, v)
    return total


def centuries_named(texts):
    out = set()
    for t in texts:
        out.update(int(m.group(1)) for m in _CENTURY_EN.finditer(t))
        for m in _CENTURY_ROMAN.finditer(t):
            r = roman(next(g for g in m.groups() if g))
            if r:
                out.add(r)
    return out


def century_as_year(year, precision, other_years, descriptions):
    if year is None or (precision is not None and precision < 9) or not (0 < abs(year) < 100):
        return False
    if abs(year) > 1 and abs(year) in centuries_named(descriptions):
        return True
    if not (0 < year <= 21):
        return False
    return any(y - year >= CENTURY_GAP_YEARS and y >= (year - 1) * 100 + 1 for y in other_years)


def wd_span(times, name_years=(), descriptions=(), stats=None, used=None):
    def side(props):
        vals = []
        for p in props:
            for y, prec, rank in times.get(p, []):
                vals.append(((y, prec, p), rank))
        return wd_best(vals)

    starts, ends = side(("P571", "P580")), side(("P576", "P582"))
    every = [y for y, _, _ in starts + ends] + list(name_years)

    def clean(vals):
        kept = []
        for y, prec, p in vals:
            if century_as_year(y, prec, [o for o in every if o != y], descriptions):
                if stats is not None:
                    stats["century"] = stats.get("century", 0) + 1
                continue
            if used is not None:
                used.add(p)
            kept.append(wd_range(y, prec))
        return kept

    s, e = clean(starts), clean(ends)
    start = (min(r[0] for r in s), min(r[1] for r in s)) if s else None
    end = (max(r[0] for r in e), max(r[1] for r in e)) if e else None
    if start and end and end[1] < start[0]:
        start, end = end, start
    return start, end


def bound(r):
    if r is None:
        return None
    return {"in": str(r[0])} if r[0] == r[1] else {"earliest": str(r[0]), "latest": str(r[1])}


def when_ranges(start, end):
    span = {}
    if start is not None:
        span["start"] = bound(start)
    if end is not None:
        span["end"] = bound(end)
    return {"timespans": [span]} if span else None


def date_source(used):
    for props, name in ((("P580", "P582"), "wikidata-p580"), (("P571",), "wikidata-p571"), (("P576",), "wikidata-p576")):
        if any(p in used for p in props):
            return name
    return None


PERIODO_SCHEMES = {
    "Q41": ("p0ds9qj", "p0gtzvd", "p0qp9rs", "p03wskd"),
}
PERIODO_ALIAS_TABLE = [
    ("Q486761", "classical antiquity", "p0ds9qjpdcd", "BSA Antiquity (Archaic … Late Antique)"),
    ("Q11772", "Ancient Greece", "p0ds9qjpdcd", "BSA Antiquity"),
    ("Q217050", "Late antiquity", "p0ds9qjqppc", "BSA Late Antique"),
    ("Q12554", "Middle Ages", "p0ds9qj2b54", "BSA Medieval/Frankish"),
    ("Q36422", "Neolithic", "p0ds9qj3x2t", "BSA Neolithic"),
    ("Q428995", "Hellenistic period", "p0ds9qjmv48", "BSA Hellenistic"),
    ("Q51644", "Early Christianity", "p0ds9qj5k9r", "BSA Early Christian"),
    ("Q11761", "Bronze Age", "p0ds9qjq7b2", "BSA Bronze Age"),
    ("Q130253", "Chalcolithic", "p0ds9qj3fwb", "BSA Final Neolithic or Chalcolithic"),
    ("Q843745", "Classical Greece", "p0ds9qj2hxw", "BSA Classical"),
    ("Q271834", "Archaic Greece", "p0ds9qjwzmx", "BSA Archaic"),
    ("Q181264", "Mycenaean Greece", "p0ds9qjn6xc", "BSA Late Helladic"),
    ("Q134178", "Minoan civilization", "p0ds9qj9kdj", "BSA Bronze Age Minoan"),
    ("Q318144", "Cycladic civilization", "p0ds9qjhmqs", "BSA Bronze Age Cycladic"),
    ("Q871792", "Ottoman Greece", "p0ds9qj2nvc", "BSA Ottoman"),
    ("Q12544", "Byzantine Empire", "p0ds9qjcznw", "BSA Byzantine"),
    ("Q2905322", "Byzantine Greece", "p0ds9qjcznw", "BSA Byzantine"),
    ("Q2277", "Roman Empire", "p0ds9qjwwfx", "BSA Roman"),
    ("Q1747689", "Ancient Rome", "p0ds9qjwwfx", "BSA Roman"),
    ("Q40203", "Paleolithic", "p0ds9qjsdpq", "BSA Paleolithic"),
    ("Q1471923", "Early Bronze Age", "p0ds9qjkz7p", "BSA Early Bronze Age"),
    ("Q20529907", "Early Iron Age", "p0ds9qjrvwn", "BSA Early Iron Age"),
    ("Q57449747", "Greek early classical period", "p0ds9qjbp46", "BSA Early Classical"),
    ("Q57449805", "Greek late classical period", "p0ds9qj9fg4", "BSA Late Classical"),
    ("Q99299757", "High Classical", "p0ds9qjghsd", "BSA High Classical"),
    ("Q852337", "geometric art", "p0ds9qjkzn8", "BSA Geometric"),
]
PERIODO_ALIASES = {qid: periodo_id for qid, _wikidata_label, periodo_id, _periodo_label in PERIODO_ALIAS_TABLE}


def periodo_year(raw):
    try:
        y = int(str(raw).strip())
    except (TypeError, ValueError):
        return None
    return y - 1 if y <= 0 else y


def periodo_bound(b):
    i = (b or {}).get("in") or {}
    if "year" in i:
        y = periodo_year(i["year"])
        return None if y is None else (y, y)
    lo, hi = periodo_year(i.get("earliestYear")), periodo_year(i.get("latestYear"))
    if lo is None and hi is None:
        return None
    return (lo if lo is not None else hi, hi if hi is not None else lo)


def label_key(s):
    s = re.sub(r"\s+", " ", (s or "").strip().lower())
    s = re.sub(r"^the ", "", s)
    return re.sub(r" period$", "", s)


def periodo_index(dump):
    periods, titles = {}, {}
    for aid, a in sorted((dump.get("authorities") or {}).items()):
        src = a.get("source") or {}
        titles[aid] = src.get("title") or (src.get("partOf") or {}).get("title") or aid
        for pid, p in sorted((a.get("periods") or {}).items()):
            start, stop = periodo_bound(p.get("start")), periodo_bound(p.get("stop"))
            if start is None or stop is None or stop[1] < start[0]:
                continue
            labels = {label_key(p.get("label"))}
            for lang in ("en", "eng"):
                labels.update(label_key(x) for x in (p.get("localizedLabels") or {}).get(lang, []))
            same = p.get("sameAs") or []
            same = [same] if isinstance(same, str) else same
            wd = {m.group(1) for x in same for m in [re.search(r"wikidata\.org/(?:entity|wiki)/(Q\d+)", str(x))] if m}
            periods[pid] = {"id": pid, "label": (p.get("label") or "").strip(), "labels": labels - {""},
                            "authority": aid, "start": start, "stop": stop, "wikidata": wd}
    return {"periods": periods, "titles": titles}


def load_periodo(path):
    raw = open(path, "rb").read()
    if raw[:4] == b"\x28\xb5\x2f\xfd":
        try:
            from compression import zstd
        except ImportError as e:
            raise RuntimeError(f"{path} is zstd-compressed: decompress it first (zstd -d)") from e
        raw = zstd.decompress(raw)
    idx = periodo_index(json.loads(raw.decode("utf-8")))
    idx["sha256"] = hashlib.sha256(raw).hexdigest()
    return idx


def periodo_period(qid, label, countries, periodo):
    if not periodo:
        return None
    ps = periodo["periods"]
    authorities = []
    for c in sorted(countries):
        for a in PERIODO_SCHEMES.get(c, ()):
            if a not in authorities:
                authorities.append(a)
    if not authorities:
        return None
    alias = ps.get(PERIODO_ALIASES.get(qid, ""))
    if alias and alias["authority"] in authorities:
        return alias
    key = label_key(label)
    for test in (lambda p: qid in p["wikidata"], lambda p: bool(key) and key in p["labels"]):
        for a in authorities:
            hits = [p for p in ps.values() if p["authority"] == a and test(p)]
            if len(hits) == 1:
                return hits[0]
    return None


def periodo_dating(periods, countries, labels, periodo):
    if not periods:
        return None
    found = []
    for q in sorted(periods, key=lambda x: int(x[1:]) if x[1:].isdigit() else 0):
        p = periodo_period(q, labels.get(q, ""), countries, periodo)
        if p is None:
            return None
        if p not in found:
            found.append(p)
    start = (min(p["start"][0] for p in found), min(p["start"][1] for p in found))
    end = (max(p["stop"][0] for p in found), max(p["stop"][1] for p in found))
    return start, end, found


def wd_point(row):
    try:
        return float(literal(row.get("lon"))[0]), float(literal(row.get("lat"))[0])
    except (TypeError, ValueError):
        return None


def wikidata(src_dir, out, scope=DEFAULT_SCOPE, periodo=None):
    stats = {"scope": scope.describe(), "items": 0, "kept": 0, "names": 0, "links": 0, "dated": 0, "described": 0, "century": 0,
             "unplaced": 0, "heritage": 0, "heritage_only": 0, "registers": 0, "dated_by": {}, "by_class": {},
             "p2348": 0, "p2348_unresolved": 0}
    if periodo:
        stats["periodo_sha256"] = periodo.get("sha256")
    kinds = dict(WD_ROOTS)
    order = {q: i for i, (q, _) in enumerate(WD_ROOTS)}
    core = {}
    for r in tsv_rows(os.path.join(src_dir, "core.tsv")):
        q, root = qid(r.get("item")), qid(r.get("root"))
        if not q or (root is not None and root not in kinds) or (root is None and (r.get("root") or "").strip()):
            continue
        point = wd_point(r)
        if point is None or not scope.contains(*point):
            stats["unplaced"] += point is None
            continue
        lon, lat = point
        cur = core.get(q)
        pt = (r5(lon), r5(lat))
        if cur is None:
            core[q] = {"root": root, "points": {pt}}
        else:
            if root is not None and (cur["root"] is None or order[root] < order[cur["root"]]):
                cur["root"] = root
            cur["points"].add(pt)
    stats["items"] = len(core)
    names = {}

    def add_name(q, n):
        if q in core:
            names.setdefault(q, []).append(n)

    for kind in ("labels", "aliases", "native"):
        path = os.path.join(src_dir, f"{kind}.tsv")
        if not os.path.exists(path):
            continue
        for r in tsv_rows(path):
            q = qid(r.get("item"))
            text, lang = literal(r.get("name"))
            kept = scope.lang(lang)
            if q and text and (kind == "native" or kept is not None):
                add_name(q, name_obj(text, kept or ""))
    labels = {}
    for r in tsv_rows(os.path.join(src_dir, "labels.tsv")):
        q = qid(r.get("item"))
        text, lang = literal(r.get("name"))
        if q in core and text:
            labels.setdefault(q, {})[lang] = text
    path = os.path.join(src_dir, "official.tsv")
    if os.path.exists(path):
        for r in tsv_rows(path):
            q = qid(r.get("item"))
            text, lang = literal(r.get("name"))
            if q and text:
                s = wd_year(r["start"]) if r.get("start") else None
                e = wd_year(r["end"]) if r.get("end") else None
                add_name(q, name_obj(text, scope.lang(lang) or "", when(s, e)))
    times = {}
    for prop in WD_TIMES:
        for r in tsv_rows(os.path.join(src_dir, f"time_{prop}.tsv")):
            q, y = qid(r.get("item")), wd_year(r.get("t"))
            if q in core and y is not None:
                times.setdefault(q, {}).setdefault(prop, []).append(
                    (y, wd_precision(r.get("prec")), r.get("rank") or ""))
    descs = {}
    path = os.path.join(src_dir, "descriptions.tsv")
    if os.path.exists(path):
        for r in tsv_rows(path):
            q = qid(r.get("item"))
            text, lang = literal(r.get("d"))
            if q in core and text and scope.lang(lang):
                descs.setdefault(q, {})[lang] = text
    native_langs = {}
    path = os.path.join(src_dir, "native.tsv")
    if os.path.exists(path):
        for r in tsv_rows(path):
            q = qid(r.get("item"))
            _, lang = literal(r.get("name"))
            if q in core and scope.lang(lang):
                native_langs.setdefault(q, set()).add(lang)
    ids = {}
    for prop in WD_IDS:
        for r in tsv_rows(os.path.join(src_dir, f"id_{prop}.tsv")):
            q = qid(r.get("item"))
            v, _ = literal(r.get("v"))
            if q in core and v:
                ids.setdefault(q, set()).add((prop, v.strip()))

    def values(name, keep_rank=False):
        out_ = {}
        path_ = os.path.join(src_dir, f"{name}.tsv")
        if not os.path.exists(path_):
            return out_
        for r in tsv_rows(path_):
            q = qid(r.get("item"))
            if q not in core:
                continue
            v = qid(r.get("v")) or literal(r.get("v"))[0].strip()
            if v:
                out_.setdefault(q, set()).add(v)
        return out_

    def item_labels(name):
        out_ = {}
        path_ = os.path.join(src_dir, f"{name}.tsv")
        if not os.path.exists(path_):
            return out_
        for r in tsv_rows(path_):
            v = qid(r.get("v"))
            text, lang = literal(r.get("name"))
            if v and text and (lang == "en" or v not in out_):
                out_[v] = text
        return out_

    p31, countries, periods = values("p31"), values("country"), values("period")
    registers = {}
    for prop in WD_REGISTERS:
        for q, vs in values(f"reg_{prop}").items():
            registers.setdefault(q, {})[prop] = sorted(vs)
    heritage = {}
    path = os.path.join(src_dir, "heritage.tsv")
    if os.path.exists(path):
        for r in tsv_rows(path):
            q, v = qid(r.get("item")), qid(r.get("v"))
            if q in core and v and WD_RANK_DEPRECATED not in (r.get("rank") or ""):
                s_ = wd_year(r["start"]) if r.get("start") else None
                e_ = wd_year(r["end"]) if r.get("end") else None
                heritage.setdefault(q, set()).add((v, s_, e_))
    heritage_labels, period_labels = item_labels("heritage_labels"), item_labels("period_labels")

    def keep(q):
        if core[q]["root"] != WD_SETTLEMENT:
            return True
        if q in ids or q in times or q in heritage or q in registers:
            return True
        return any(n.get("when") or n.get("lang") in HISTORICAL_LANGS for n in names.get(q, []))

    def features():
        for q in sorted(core, key=lambda x: int(x[1:])):
            if not keep(q):
                continue
            root = core[q]["root"]
            facts = {"p31": p31.get(q, set()), "countries": countries.get(q, set()),
                     "periods": periods.get(q, set()), "period_labels": period_labels,
                     "heritage": heritage.get(q, set()), "heritage_labels": heritage_labels,
                     "registers": registers.get(q, {}), "periodo": periodo}
            yield wd_feature(q, core[q], kinds[root] if root else "site", labels.get(q, {}), names.get(q, []),
                             times.get(q, {}), ids.get(q, set()), stats,
                             wd_descriptions(descs.get(q, {}), native_langs.get(q, set())), facts)

    stats["kept"] = write_ndjson_gz(out, features())
    return stats


WD_LINK = {"P1566": ("exactMatch", "gn"), "P1584": ("closeMatch", "pl"), "P1667": ("closeMatch", "tgn")}


def wd_descriptions(by_lang, native_langs):
    langs = (["en"] if "en" in by_lang else []) + sorted(l for l in native_langs if l != "en" and l in by_lang)
    if not langs:
        langs = next(([l] for l in CORPUS_LANGS + WINDOW_MODERN_LANGS + WORLD_MODERN_LANGS + ANCIENT_LANGS
                       if l in by_lang), [])
    return [{"value": by_lang[l], "lang": l} for l in langs]


def _name_years(names):
    out = []
    for n in names:
        for ts in (n.get("when") or {}).get("timespans", []):
            for k in ("start", "end"):
                v = (ts.get(k) or {}).get("in")
                if v is not None:
                    out.append(int(v))
    return out


def qid_order(q):
    return (int(q[1:]) if q[1:].isdigit() else 0, q)


def wd_dating(times, names, descriptions, facts, stats):
    used = set()
    start, end = wd_span(times, _name_years(names), descriptions, stats, used)
    if start or end:
        return start, end, date_source(used), []
    periods = facts.get("periods") or set()
    if periods:
        stats["p2348"] = stats.get("p2348", 0) + 1
    got = periodo_dating(periods, facts.get("countries") or set(), facts.get("period_labels") or {},
                         facts.get("periodo"))
    if got is None:
        if periods:
            stats["p2348_unresolved"] = stats.get("p2348_unresolved", 0) + 1
        return None, None, None, []
    start, end, found = got
    return start, end, "p2348-periodo:" + "+".join(p["id"] for p in found), found


def wd_feature(q, core, kind, labels, names, times, ids, stats, descriptions=(), facts=None):
    facts = facts or {}
    title = next((labels[l] for l in TITLE_LANGS if l in labels), None) \
        or next((labels[l] for l in sorted(labels)), q)
    start, end, source, found = wd_dating(times, names, [d["value"] for d in descriptions], facts, stats)
    props = {"title": title, "kind": kind, "source": WIKIDATA_SOURCE}
    if core["root"]:
        props["class"] = core["root"]
    stats["by_class"][core["root"] or WD_HERITAGE] = stats["by_class"].get(core["root"] or WD_HERITAGE, 0) + 1
    if facts.get("p31"):
        props["p31"] = sorted(facts["p31"], key=qid_order)
    heritage = facts.get("heritage") or set()
    if heritage:
        hl = facts.get("heritage_labels") or {}
        props["heritage"] = [dict({"id": d}, **({"label": hl[d]} if d in hl else {}),
                                  **({"start": s} if s is not None else {}), **({"end": e} if e is not None else {}))
                             for d, s, e in sorted(heritage, key=lambda h: (qid_order(h[0]), h[1] or 0, h[2] or 0))]
        stats["heritage"] += 1
        stats["heritage_only"] += 0 if core["root"] else 1
    if facts.get("registers"):
        props["registers"] = {k: list(v) for k, v in sorted(facts["registers"].items())}
        stats["registers"] += 1
    periods = facts.get("periods") or set()
    if periods:
        pl = facts.get("period_labels") or {}
        props["periods"] = [dict({"id": v}, **({"label": pl[v]} if v in pl else {})) for v in sorted(periods, key=qid_order)]
    span = when_ranges(start, end)
    if span:
        stats["dated"] += 1
        stats["dated_by"][source.split(":")[0]] = stats["dated_by"].get(source.split(":")[0], 0) + 1
        props["date_source"] = source
        if found:
            titles = (facts.get("periodo") or {}).get("titles", {})
            props["periodo"] = [{"id": p["id"], "label": p["label"], "authority": p["authority"],
                                 "authorityTitle": titles.get(p["authority"], p["authority"])} for p in found]
    else:
        props["modern"] = True
    lon, lat = min(core["points"])
    ns = dedup_names([name_obj(title, "en" if labels.get("en") == title else "")] + list(names))
    links = sorted(({"type": WD_LINK[p][0], "identifier": f"{WD_LINK[p][1]}:{v}"} for p, v in ids if p in WD_LINK),
                   key=lambda l: (l["identifier"], l["type"]))
    stats["names"] += len(ns)
    stats["links"] += len(links)
    stats["described"] = stats.get("described", 0) + (1 if descriptions else 0)
    f = {"@id": f"http://www.wikidata.org/entity/{q}", "type": "Feature", "properties": props,
         "geometry": {"type": "Point", "coordinates": [lon, lat]}, "names": ns}
    if core["root"]:
        f["types"] = [{"identifier": f"wd:{core['root']}", "label": kind}]
    if span:
        f["when"] = span
    if links:
        f["links"] = links
    if descriptions:
        f["descriptions"] = list(descriptions)
    return f


TGN_SOURCE = "Getty Thesaurus of Geographic Names (TGN), ODC-By 1.0"
_G = "http://vocab.getty.edu/"
_GVP = "<http://vocab.getty.edu/ontology#"
_P_TYPE = "<http://www.w3.org/1999/02/22-rdf-syntax-ns#type>"
_P_LAT, _P_LONG = "<http://www.w3.org/2003/01/geo/wgs84_pos#lat>", "<http://www.w3.org/2003/01/geo/wgs84_pos#long>"
_P_PREF, _P_ALT = "<http://www.w3.org/2008/05/skos-xl#prefLabel>", "<http://www.w3.org/2008/05/skos-xl#altLabel>"
_P_LITERAL = "<http://www.w3.org/2008/05/skos-xl#literalForm>"
_P_NOTE, _P_VALUE = "<http://www.w3.org/2004/02/skos/core#scopeNote>", "<http://www.w3.org/1999/02/22-rdf-syntax-ns#value>"
_P_PTYPE = _GVP + "placeTypePreferred>"
_P_PREF_GVP = _GVP + "prefLabelGVP>"
_P_START, _P_END, _P_HISTORIC = _GVP + "estStart>", _GVP + "estEnd>", _GVP + "historicFlag>"
TGN_PLACE_CLASSES = {"AdminPlaceConcept", "PhysPlaceConcept", "PhysAdminPlaceConcept"}
TGN_OPEN_YEARS = 5000

TGN_HISTORICAL_TYPE = re.compile(r"\b(ancient|archaeolog|deserted|abandoned|former|historical|lost|ruin|necropol|"
                                 r"tell\b|tumul|hillfort|oppid|colon(y|ia)\b|classical|medieval|prehistoric)", re.I)
TGN_POLITY_TYPE = re.compile(r"\b(nation|empire|kingdom|sovereign|state|republic|principality|sultanate|caliphate|"
                             r"khanate|emirate|duchy|county palatine|polity|confederation)\b", re.I)
TGN_REGION_TYPE = re.compile(r"\b(region|province|district|department|county|canton|administrative|division|"
                             r"governorate|prefecture|territory|oblast|kray|krai|vilayet|satrapy|diocese|area)\b", re.I)


def nt_split(line):
    line = line.strip()
    if not line or line.startswith("#"):
        return None
    parts = line.split(" ", 2)
    if len(parts) < 3:
        return None
    o = parts[2]
    if o.endswith(" ."):
        o = o[:-2].rstrip()
    elif o.endswith("."):
        o = o[:-1].rstrip()
    return parts[0], parts[1], o


def nt_triples(z, member, predicates):
    wanted = {p.encode() for p in predicates}
    with z.open(member) as fh:
        for raw in fh:
            sp = raw.find(b" ")
            if sp < 0:
                continue
            ep = raw.find(b" ", sp + 1)
            if raw[sp + 1:ep] not in wanted:
                continue
            t = nt_split(raw.decode("utf-8", "replace"))
            if t:
                yield t


def getty_id(term, kind):
    pre = "<" + _G + kind + "/"
    if not term.startswith(pre) or not term.endswith(">"):
        return None
    return term[len(pre):-1]


def nt_literal(o):
    m = re.match(r'^"(.*)"(?:@([A-Za-z0-9-]+)|\^\^<([^>]+)>)?$', o, re.S)
    if not m:
        return o, "", ""
    return unescape(m.group(1)), (m.group(2) or "").lower(), m.group(3) or ""


def tgn_lang(tag):
    tag = (tag or "").lower()
    if not tag or "-latn" in tag:
        return ""
    return tag.split("-")[0]


def tgn_year(o):
    text, _, _ = nt_literal(o)
    m = re.match(r"^(-?)0*(\d+)$", text.strip())
    if not m:
        return None
    y = int(m.group(1) + (m.group(2) or "0"))
    if y == 0 or abs(y) >= TGN_OPEN_YEARS:
        return None
    return y


def tgn_kind(classes, type_label):
    if "PhysPlaceConcept" in classes and not ({"AdminPlaceConcept", "PhysAdminPlaceConcept"} & classes):
        return "feature"
    label = type_label or ""
    if TGN_POLITY_TYPE.search(label):
        return "polity"
    if TGN_REGION_TYPE.search(label):
        return "region"
    return "site"


def getty_members(z, *suffixes):
    names = z.namelist()
    return [m for suf in suffixes for m in names if m.endswith(suf)]


def aat_labels(aat_zip, wanted):
    if not wanted:
        return {}
    with zipfile.ZipFile(aat_zip) as z:
        members = getty_members(z, "1Subjects.nt", "2Terms.nt")
        gvp, pref = {}, {}
        for m in members:
            for s, p, o in nt_triples(z, m, [_P_PREF_GVP, _P_PREF]):
                a, t = getty_id(s, "aat"), getty_id(o, "aat/term")
                if a in wanted and t and (t.endswith("-en") or t.endswith("-en-us")):
                    (gvp if p == _P_PREF_GVP else pref).setdefault(a, t)
        by_term = {}
        for a in wanted:
            t = gvp.get(a) or pref.get(a)
            if t:
                by_term[t] = a
        out = {}
        for m in getty_members(z, "2Terms.nt"):
            for s, _, o in nt_triples(z, m, [_P_LITERAL]):
                t = getty_id(s, "aat/term")
                if t in by_term:
                    out.setdefault(by_term[t], nt_literal(o)[0])
    return out


def tgn(tgn_zip, aat_zip, out, scope=DEFAULT_SCOPE):
    stats = {"scope": scope.describe(), "window": 0, "candidates": 0, "kept": 0, "names": 0, "dated": 0,
             "described": 0}
    with zipfile.ZipFile(tgn_zip) as z:
        def scan(suffixes, predicates):
            for m in getty_members(z, *suffixes):
                yield from nt_triples(z, m, predicates)

        lat, lon = {}, {}
        for s, p, o in scan(["Coordinates.nt"], [_P_LAT, _P_LONG]):
            i = getty_id(s, "tgn")
            if not i or not i.endswith("-place"):
                continue
            v = float(nt_literal(o)[0])
            (lat if p == _P_LAT else lon)[i[:-6]] = v
        where = {i: (r5(lon[i]), r5(lat[i])) for i in lat if i in lon and scope.contains(lon[i], lat[i])}
        stats["window"] = len(where)
        del lat, lon

        classes, ptype, terms, notes = {}, {}, {}, {}
        for s, p, o in scan(["1Subjects.nt", "PlaceTypes.nt", "2Terms.nt", "ScopeNotes.nt"],
                            [_P_TYPE, _P_PTYPE, _P_PREF, _P_ALT, _P_NOTE]):
            i = getty_id(s, "tgn")
            if i not in where:
                continue
            if p == _P_TYPE:
                if o.startswith(_GVP):
                    classes.setdefault(i, set()).add(o[len(_GVP):-1])
            elif p == _P_PTYPE:
                ptype.setdefault(i, getty_id(o, "aat"))
            elif p == _P_NOTE:
                n = getty_id(o, "tgn/scopeNote")
                if n:
                    notes[n] = i
            else:
                t = getty_id(o, "tgn/term")
                if t:
                    terms[t] = (i, p == _P_PREF)
        places = {i for i in where if classes.get(i, set()) & TGN_PLACE_CLASSES}
        stats["candidates"] = len(places)

        names, title = {}, {}
        info = {}
        for s, p, o in scan(["2Terms.nt"], [_P_LITERAL, _P_START, _P_END, _P_HISTORIC]):
            t = getty_id(s, "tgn/term")
            if t not in terms or terms[t][0] not in places:
                continue
            d = info.setdefault(t, {})
            if p == _P_LITERAL:
                d["text"], d["tag"], _ = nt_literal(o)
            elif p == _P_START:
                d["start"] = tgn_year(o)
            elif p == _P_END:
                d["end"] = tgn_year(o)
            else:
                d["historic"] = o.rstrip(">").rsplit("/", 1)[-1].lower() in ("historic", "both")
        for t in sorted(info):
            d = info[t]
            if not d.get("text"):
                continue
            i, pref = terms[t]
            lang = scope.lang(tgn_lang(d.get("tag")))
            if lang is None:
                continue
            names.setdefault(i, []).append(name_obj(d["text"], lang, when(d.get("start"), d.get("end")),
                                                    bool(d.get("historic"))))
            if pref and (i not in title or lang == "en"):
                title[i] = d["text"]
        del info, terms

        described = {}
        if notes:
            for s, _, o in scan(["ScopeNotes.nt"], [_P_VALUE]):
                n = getty_id(s, "tgn/scopeNote")
                if n in notes and notes[n] in places:
                    text, tag, _ = nt_literal(o)
                    if text.strip() and tag in ("", "en"):
                        described.setdefault(notes[n], text.strip())

    labels = aat_labels(aat_zip, {ptype[i] for i in places if ptype.get(i)}) if aat_zip else {}

    def keep(i):
        if TGN_HISTORICAL_TYPE.search(labels.get(ptype.get(i), "") or ""):
            return True
        return any(n.get("historic") or n.get("when") or n.get("lang") in HISTORICAL_LANGS for n in names.get(i, []))

    def features():
        for i in sorted(places, key=int):
            if not keep(i) or not names.get(i):
                continue
            label = labels.get(ptype.get(i))
            ns = dedup_names(names[i])
            t = title.get(i) or ns[0]["toponym"]
            props = {"title": t, "kind": tgn_kind(classes.get(i, set()), label), "source": TGN_SOURCE, "modern": True}
            if label:
                props["placeType"] = label
            f = {"@id": f"{_G}tgn/{i}", "type": "Feature", "properties": props,
                 "geometry": {"type": "Point", "coordinates": list(where[i])}, "names": ns}
            if ptype.get(i):
                f["types"] = [{"identifier": f"aat:{ptype[i]}", "label": label or ptype[i]}]
            if i in described:
                f["descriptions"] = [{"value": described[i], "lang": "en"}]
                stats["described"] += 1
            stats["names"] += len(ns)
            stats["dated"] += 1 if any(n.get("when") for n in ns) else 0
            yield f

    stats["kept"] = write_ndjson_gz(out, features())
    return stats


def count_features(path):
    n = 0
    with gzip.open(path, "rt", encoding="utf-8") as fh:
        for _ in fh:
            n += 1
    return n


def pin(manifest, name, path, extra):
    doc = json.load(open(manifest)) if os.path.exists(manifest) else {"extracts": []}
    entry = next((e for e in doc["extracts"] if e["name"] == name), None)
    if entry is None:
        entry = {"name": name}
        doc["extracts"].append(entry)
    entry.update({"file": os.path.basename(path), "sha256": sha256(path), "bytes": os.path.getsize(path),
                  "features": count_features(path)})
    for kv in extra:
        k, _, v = kv.partition("=")
        entry[k] = v
    doc["extracts"].sort(key=lambda e: e["name"])
    with open(manifest, "w") as fh:
        json.dump(doc, fh, indent=2, sort_keys=True, ensure_ascii=False)
        fh.write("\n")
    return entry


def cache_dir(env=None):
    env = os.environ if env is None else env
    base = (env.get("XDG_CACHE_HOME") or "").strip() or os.path.join(env.get("HOME") or os.path.expanduser("~"), ".cache")
    return os.path.join(base, "histmersion", "gazetteer")


def out_path(name, out_dir=None, env=None):
    if os.path.dirname(name):
        return name
    d = out_dir or cache_dir(env)
    os.makedirs(d, exist_ok=True)
    return os.path.join(d, name)


OPTIONS = ("out", "bbox", "langs", "endpoint", "periodo")


def split_options(argv):
    rest, opts = [], {}
    it = iter(argv)
    for a in it:
        key = a[2:].split("=", 1)[0] if a.startswith("--") else None
        if key in OPTIONS:
            opts[key] = a.split("=", 1)[1] if "=" in a else next(it, None)
        else:
            rest.append(a)
    return opts, rest


def split_out(argv):
    opts, rest = split_options(argv)
    return opts.get("out"), rest


def fetch_args(args, endpoint=None):
    if len(args) >= 2:
        return args[0], args[1]
    return endpoint or WD_ENDPOINT, args[0]


def main(argv):
    opts, argv = split_options(argv)
    out = opts.get("out")
    try:
        scope = Scope(parse_bbox(opts.get("bbox")), parse_langs(opts.get("langs")))
    except ValueError as e:
        print(e, file=sys.stderr)
        return 2
    if len(argv) >= 4 and argv[0] == "geonames":
        print(json.dumps(geonames(argv[1], argv[2], out_path(argv[3], out), scope), indent=2))
    elif len(argv) >= 2 and argv[0] == "wikidata-fetch":
        endpoint, out_dir = fetch_args(argv[1:], opts.get("endpoint"))
        print(json.dumps(wikidata_fetch(endpoint, out_dir, scope=scope), indent=2))
    elif len(argv) >= 3 and argv[0] == "wikidata":
        periodo = load_periodo(opts["periodo"]) if opts.get("periodo") else None
        print(json.dumps(wikidata(argv[1], out_path(argv[2], out), scope, periodo), indent=2))
    elif len(argv) >= 4 and argv[0] == "tgn":
        print(json.dumps(tgn(argv[1], argv[2] or None, out_path(argv[3], out), scope), indent=2))
    elif len(argv) >= 4 and argv[0] == "pin":
        print(json.dumps(pin(argv[1], argv[2], out_path(argv[3], out), argv[4:]), indent=2))
    else:
        print(__doc__, file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
