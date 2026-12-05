package com.histmersion.api.library.search

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.operation.{
  Catalogue,
  Operation,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.findings.Finding
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.{query, stringToPath, EndpointInput}

sealed trait SearchOperations[I, O]

object SearchOperations extends Catalogue[SearchOperations], Rendered[SearchOperations]:
  def markdown[I, O](declared: SearchOperations[I, O], answer: O): Markdown = declared match
    case Sources => SearchMarkdown.found(answer)
    case Quick   => SearchMarkdown.listed(answer)
    case Feed    =>
      SearchMarkdown.spots(
        Spot.Page.of(total = Search.Count.counted(answer.size), hits = answer, offset = Search.Count.counted(0))
      )
    case Spots    => SearchMarkdown.spots(answer)
    case Labels   => SearchMarkdown.facets(answer)
    case Timeline => Histogram.markdown(answer)

  case object Sources extends SearchOperations[Search.Asked, Search.Found] with Requires[Permission.LibraryRead]
  case object Labels extends SearchOperations[Facet.Asked, Vector[Facet]] with Requires[Permission.LibraryRead]
  case object Timeline extends SearchOperations[Histogram.Asked, Histogram] with Requires[Permission.LibraryRead]
  case object Quick
      extends SearchOperations[(Option[Search.Words], Option[Search.Count]), Vector[Search.Listed]]
      with Requires[Permission.LibraryRead]
  case object Feed extends SearchOperations[Spot.Asked, Vector[Spot]] with Requires[Permission.LibraryRead]
  case object Spots extends SearchOperations[Spot.Asked, Spot.Page] with Requires[Permission.LibraryRead]

  def operations: Vector[Catalogue.Declared[SearchOperations, ?, ?]] =
    val sources: Catalogue.Declared[SearchOperations, ?, ?] = declare(Sources)
    val quick: Catalogue.Declared[SearchOperations, ?, ?] = declare(Quick)
    val feed: Catalogue.Declared[SearchOperations, ?, ?] = declare(Feed)
    val spots: Catalogue.Declared[SearchOperations, ?, ?] = declare(Spots)
    val labels: Catalogue.Declared[SearchOperations, ?, ?] = declare(Labels)
    val timeline: Catalogue.Declared[SearchOperations, ?, ?] = declare(Timeline)
    Vector(sources, quick, feed, spots, labels, timeline)

  private def binned: EndpointInput[Histogram.Asked] =
    query[Option[Histogram.Axis]]("by")
      .description(
        "time (the bars) | region | time,region | region,time: a nested tree of counts, by adaptive time " +
          "buckets and/or the gazetteer from continents down"
      )
      .and(query[Option[Histogram.Unit]]("unit").description("sources (default), findings or starts"))
      .and(asked)
      .and(query[Option[Histogram.Depth]]("depth").description("How deep the tree nests, 1-3 (default: configured)"))
      .and(
        query[Option[Year]]("asOf").description(
          "The signed year the region hierarchy is read at (default: the window's middle; time,region reads " +
            "each bucket at its own middle)"
        )
      )
      .and(
        query[Option[Histogram.Samples]]("samples")
          .description("Sources named under each leaf, 0-5 (default: configured)")
      )
      .and(query[Option[Histogram.Width]]("size").description("Years per bucket (default: adaptive to the window)"))
      .mapTo[Histogram.Asked]

  private def facetsCodec: JsonValueCodec[Vector[Facet]] = summon[KindlingsJsonValueCodec[Vector[Facet]]]

  private def facetsShape: KindlingsSchema[Vector[Facet]] = summon[KindlingsSchema[Vector[Facet]]]

  private def faceted: EndpointInput[Facet.Asked] =
    query[Facet.Field]("field")
      .description("tags|authors|places|topics|status|provenance")
      .and(query[Option[Facet.Prefix]]("prefix").description("Case-insensitive prefix of the values listed"))
      .and(asked)
      .mapTo[Facet.Asked]

  private def spotsCodec: JsonValueCodec[Vector[Spot]] = summon[KindlingsJsonValueCodec[Vector[Spot]]]

  private def spotsShape: KindlingsSchema[Vector[Spot]] = summon[KindlingsSchema[Vector[Spot]]]

  private def spotted: EndpointInput[Spot.Asked] =
    asked
      .and(
        query[Option[Search.Place]]("region")
          .description("A place word or id, added to `place` (the map's region box)")
      )
      .mapTo[Spot.Asked]

  private def listedCodec: JsonValueCodec[Vector[Search.Listed]] =
    summon[KindlingsJsonValueCodec[Vector[Search.Listed]]]

  private def listedShape: KindlingsSchema[Vector[Search.Listed]] = summon[KindlingsSchema[Vector[Search.Listed]]]

  private def asked: EndpointInput[Search.Asked] =
    query[Option[Search.Words]]("q")
      .description(
        "Full text (websearch syntax: bare words AND-ed, \"phrase\", -exclude, or), evaluated within one ~4 000-char chunk"
      )
      .and(
        query[List[Search.Tag]]("tag")
          .description("ALL required — every tag must be present on the source or one of its findings")
      )
      .and(
        query[List[Search.Author]]("author").description(
          "ANY matches — a case-insensitive substring of an author's name"
        )
      )
      .and(
        query[List[Search.Place]]("place")
          .description("ANY matches — a place id from `places` matches by geometry and hierarchy, a name matches text")
      )
      .and(query[List[Search.Topic]]("topic").description("ALL required — every topic must be present on the source"))
      .and(
        query[List[Search.Status]]("status")
          .description("ANY matches — foundational|current|contested|superseded|debunked|retracted|unassessed")
      )
      .and(query[Option[Year]]("yearFrom").description("Earliest publication year (inclusive)"))
      .and(query[Option[Year]]("yearTo").description("Latest publication year (inclusive)"))
      .and(query[Option[Year]]("from").description("Deep-time start, a signed year (BCE negative: 1200 BCE is -1200)"))
      .and(query[Option[Year]]("to").description("Deep-time end, a signed year (BCE negative)"))
      .and(
        query[Option[Finding.Degrees]]("minLon")
          .description("Bounding box: west longitude (a west above the east crosses the antimeridian)")
      )
      .and(query[Option[Finding.Degrees]]("minLat").description("Bounding box: south latitude"))
      .and(query[Option[Finding.Degrees]]("maxLon").description("Bounding box: east longitude"))
      .and(query[Option[Finding.Degrees]]("maxLat").description("Bounding box: north latitude"))
      .and(query[Option[Search.Sort]]("sort").description("Ordering: relevance|cited|period|year|oldest|title"))
      .and(
        query[Option[Search.Count]]("limit")
          .description("Results per page (default: the configured page size, at most the configured maximum)")
      )
      .and(
        query[Option[Search.Count]]("offset")
          .description("Skip this many results — the next page's offset is in the list's footer (`next: offset=N`)")
      )
      .and(
        query[Option[Search.TitlePart]]("title").description("Case-insensitive substring of the listed item's title")
      )
      .mapTo[Search.Asked]

  override def guidance[I, O](declared: SearchOperations[I, O]): Option[Operation.Guidance] = declared match
    case Sources =>
      Some(
        Operation.Guidance(
          "Search the corpus. The SOURCE (paper/book) is the unit of every result: each hit lists the " +
            "findings that made it match (claim, place, period) and why it matched, so you can judge " +
            "relevance without opening it. Combine free text (`q`) with any filters: `tag` (ALL " +
            "must be present), `author`/`place` (any of), `topic` (all), `status`, publication years " +
            "(`yearFrom`/`yearTo`), deep-time overlap (`from`/`to`, signed years — BCE is negative, so " +
            "1200 BCE is -1200) and a lon/lat box. A source matches a period/box/place through its own " +
            "metadata OR any of its findings. Use the `facets` tool FIRST to discover the tag/author/" +
            "place/topic vocabulary instead of guessing terms; a filter with an unknown tag returns " +
            "nothing. Page with `limit`/`offset`; `sort` is relevance|cited|period|year|oldest|title. " +
            "FTS note: an AND is evaluated within one chunk, so `sea peoples pottery` matches only when " +
            "all three words appear in the same ~4 000-char section of one source."
        )
      )
    case Spots =>
      Some(
        Operation.Guidance(
          "Findings at a place and/or deep-time range, as Markdown. Takes the SAME filters as `search`: " +
            "`q` (free text), `tag` (ALL required), `author`/`place` (any of), `topic`, `status`, " +
            "`yearFrom`/`yearTo` (publication years), `from`/`to` (signed years, BCE negative), the box. " +
            "`region` is one more `place` entry. A page at a time: `limit`, and `offset` from the footer's " +
            "`next: offset=N`. Use when you need to see individual findings rather than sources — " +
            "not when a source list with `search` would suffice."
        )
      )
    case Labels =>
      Some(
        Operation.Guidance(
          "List the vocabulary of one dimension — field = tags|authors|places|topics|status — with the " +
            "number of DISTINCT sources each value would leave inside the CURRENT filter. Use this " +
            "before `search` to learn which tags/authors/places/topics actually exist (and how big each " +
            "is), and after a search to see how to narrow it further. `prefix` does case-insensitive " +
            "prefix matching for autocompletion; the other parameters are the same filter as `search`."
        )
      )
    case Timeline =>
      Some(
        Operation.Guidance(
          "When is the evidence? Counts of sources (or findings) per adaptive time bucket across a " +
            "deep-time window. Takes the SAME filters as `search`: `q`, `tag` (ALL required), " +
            "`author`/`place` (any of), `topic`, `status`, `yearFrom`/`yearTo`, `from`/`to` " +
            "(signed years, BCE negative), bbox. `unit` is `sources` (default), `findings` or `starts`. " +
            "Returns a Markdown table with bar chart. Use when you need to see the temporal shape of the " +
            "evidence — not when individual sources or findings are needed. " +
            "USE `by` TO SEE **WHEN** AND **WHERE** THE EVIDENCE SITS BEFORE READING SOURCES: " +
            "by = region | time,region | region,time (or time with a `depth`/`samples`) returns a nested tree " +
            "of counts instead — adaptive time buckets, and/or the gazetteer from continents down — with a few " +
            "sample sources under each leaf. `depth` (1-3) is how deep it nests, `asOf` (a signed year) is when " +
            "the region hierarchy is read at (`time,region` reads each bucket at its own midpoint). Counts are " +
            "NON-ADDITIVE: a source is counted in every bucket its period overlaps and in every place that " +
            "covers it, so children never sum to their parent — the tree says how many are double-counted. " +
            "Narrow `from`/`to` or `place` to one bucket and ask again to drill into it."
        )
      )
    case Quick | Feed => None

  def operation[I, O](declared: SearchOperations[I, O]): Operation[I, O] = declared match
    case Sources =>
      Operation(
        id = Operation.Id("search"),
        summary = Operation.Summary("the sources a filter selects, with the findings that matched and why"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get.in("api" / "sources").in(asked).out(Operation.json[Search.Found])
      )
    case Quick =>
      Operation(
        id = Operation.Id("quick_search"),
        summary = Operation.Summary("the sources a text query finds, without the reasons, for the search box"),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("the page's search box asks it; an agent and the command line search with search")
        ),
        endpoint = Operation.answering.get
          .in("api" / "search")
          .in(query[Option[Search.Words]]("q"))
          .in(query[Option[Search.Count]]("limit"))
          .out(Operation.json[Vector[Search.Listed]](using listedCodec, listedShape))
      )
    case Feed =>
      Operation(
        id = Operation.Id("findings"),
        summary = Operation.Summary("the findings a filter selects, as map points, earliest first"),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("the map asks it; an agent and the command line page the same findings with geo_when")
        ),
        endpoint = Operation.answering.get
          .in("api" / "findings")
          .in(spotted)
          .out(Operation.json[Vector[Spot]](using spotsCodec, spotsShape))
      )
    case Spots =>
      Operation(
        id = Operation.Id("geo_when"),
        summary = Operation.Summary("a page of the findings a filter selects, earliest first, with the total"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get.in("api" / "findings" / "page").in(spotted).out(Operation.json[Spot.Page])
      )
    case Labels =>
      Operation(
        id = Operation.Id("facets"),
        summary = Operation.Summary("the values of one field, with how many of the filter's sources each leaves"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "facets")
          .in(faceted)
          .out(Operation.json[Vector[Facet]](using facetsCodec, facetsShape))
      )
    case Timeline =>
      Operation(
        id = Operation.Id("histogram"),
        summary = Operation.Summary("how many of the filter's sources or findings each time bucket of a window holds"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get.in("api" / "aggregate").in(binned).out(Operation.json[Histogram])
      )
