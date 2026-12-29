package com.histmersion
package api.library.search

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import api.kernel.time.Year
import api.library.findings.Finding
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.query

sealed trait SearchOperations[I, O]

object SearchOperations extends Catalogue[SearchOperations], Rendered[SearchOperations]:
  def markdown[I, O](declared: SearchOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Sources => SearchMarkdown.found(answer, asked._2)
    case Quick   => SearchMarkdown.listed(answer)
    case Feed    =>
      SearchMarkdown.spots(
        Spot.Page.of(total = Search.Count.counted(answer.size), hits = answer, offset = Search.Count.counted(0))
      )
    case Spots    => SearchMarkdown.spots(answer)
    case Labels   => SearchMarkdown.facets(answer, asked.field)
    case Timeline => Histogram.markdown(answer)

  case object Sources
      extends SearchOperations[(Search.Asked, Option[Search.Verbose]), Search.Found]
      with Requires[Permission.LibraryRead]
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

  private def binned: Input[Histogram.Asked] =
    Input
      .pair(
        Input.sextuple(
          Input.query(query[Option[Histogram.Axis]]("by").description("time | region | time,region | region,time")),
          Input.query(query[Option[Histogram.Unit]]("unit").description("sources (default), findings or starts")),
          asked,
          Input.query(query[Option[Histogram.Depth]]("depth").description("Tree depth, 1-3 (default: configured)")),
          Input.query(query[Option[Year]]("asOf").description("Signed year for the region hierarchy")),
          Input.query(
            query[Option[Histogram.Samples]]("samples").description("Sources per leaf, 0-5 (default: configured)")
          )
        ),
        Input.query(query[Option[Histogram.Width]]("size").description("Years per bucket (default: adaptive)"))
      )
      .map(tuple =>
        Histogram.Asked(
          by = tuple._1._1,
          unit = tuple._1._2,
          filter = tuple._1._3,
          depth = tuple._1._4,
          asOf = tuple._1._5,
          samples = tuple._1._6,
          size = tuple._2
        )
      )(asked => ((asked.by, asked.unit, asked.filter, asked.depth, asked.asOf, asked.samples), asked.size))

  private def facetsCodec: JsonValueCodec[Vector[Facet]] = summon[KindlingsJsonValueCodec[Vector[Facet]]]

  private def facetsShape: KindlingsSchema[Vector[Facet]] = summon[KindlingsSchema[Vector[Facet]]]

  private def faceted: Input[Facet.Asked] =
    Input
      .triple(
        Input.query(query[Facet.Field]("field").description("tags|authors|places|topics|status|provenance")),
        Input.query(query[Option[Facet.Prefix]]("prefix").description("Case-insensitive prefix of the values listed")),
        asked
      )
      .map(tuple => Facet.Asked(field = tuple._1, prefix = tuple._2, filter = tuple._3))(asked =>
        (asked.field, asked.prefix, asked.filter)
      )

  private def spotsCodec: JsonValueCodec[Vector[Spot]] = summon[KindlingsJsonValueCodec[Vector[Spot]]]

  private def spotsShape: KindlingsSchema[Vector[Spot]] = summon[KindlingsSchema[Vector[Spot]]]

  private def spotted: Input[Spot.Asked] =
    Input
      .pair(asked, Input.query(query[Option[Search.Place]]("region").description("A place word or id, added to place")))
      .map(tuple => Spot.Asked(filter = tuple._1, region = tuple._2))(asked => (asked.filter, asked.region))

  private def listedCodec: JsonValueCodec[Vector[Search.Listed]] =
    summon[KindlingsJsonValueCodec[Vector[Search.Listed]]]

  private def listedShape: KindlingsSchema[Vector[Search.Listed]] = summon[KindlingsSchema[Vector[Search.Listed]]]

  private def asked: Input[Search.Asked] =
    Input
      .quadruple(
        Input.sextuple(
          Input.query(
            query[Option[Search.Words]]("q").description("Full text: words, phrases, -exclude and or within one chunk")
          ),
          Input.query(query[List[Search.Tag]]("tag").description("ALL required, on the source or its findings")),
          Input.query(query[List[Search.Author]]("author").description("ANY author substring, ignoring case")),
          Input.query(query[List[Search.Place]]("place").description("ANY place id by hierarchy or name by text")),
          Input.query(query[List[Search.Topic]]("topic").description("ALL required on the source")),
          Input.query(query[List[Search.Status]]("status").description("ANY source status"))
        ),
        Input.sextuple(
          Input.query(query[Option[Year]]("yearFrom").description("Earliest publication year, inclusive")),
          Input.query(query[Option[Year]]("yearTo").description("Latest publication year, inclusive")),
          Input.query(query[Option[Year]]("from").description("Deep-time start, signed year (BCE negative)")),
          Input.query(query[Option[Year]]("to").description("Deep-time end, signed year (BCE negative)")),
          Input.query(
            query[Option[Finding.Degrees]]("minLon")
              .description("West longitude; west above east crosses the antimeridian")
          ),
          Input.query(query[Option[Finding.Degrees]]("minLat").description("South latitude"))
        ),
        Input.sextuple(
          Input.query(query[Option[Finding.Degrees]]("maxLon").description("East longitude")),
          Input.query(query[Option[Finding.Degrees]]("maxLat").description("North latitude")),
          Input.query(query[Option[Search.Sort]]("sort").description("relevance|cited|period|year|oldest|title")),
          Input.query(query[Option[Search.Count]]("limit").description("Results per page, capped by configuration")),
          Input.query(query[Option[Search.Count]]("offset").description("Skip this many results")),
          Input.query(query[Option[Search.TitlePart]]("title").description("Title substring, ignoring case"))
        ),
        Input.query(query[Option[Search.Goal]]("goal").description("Only the sources linked to this goal (its slug)"))
      )
      .map(tuple =>
        Search.Asked(
          q = tuple._1._1,
          tag = tuple._1._2,
          author = tuple._1._3,
          place = tuple._1._4,
          topic = tuple._1._5,
          status = tuple._1._6,
          yearFrom = tuple._2._1,
          yearTo = tuple._2._2,
          from = tuple._2._3,
          to = tuple._2._4,
          minLon = tuple._2._5,
          minLat = tuple._2._6,
          maxLon = tuple._3._1,
          maxLat = tuple._3._2,
          sort = tuple._3._3,
          limit = tuple._3._4,
          offset = tuple._3._5,
          title = tuple._3._6,
          goal = tuple._4
        )
      )(asked =>
        (
          (asked.q, asked.tag, asked.author, asked.place, asked.topic, asked.status),
          (asked.yearFrom, asked.yearTo, asked.from, asked.to, asked.minLon, asked.minLat),
          (asked.maxLon, asked.maxLat, asked.sort, asked.limit, asked.offset, asked.title),
          asked.goal
        )
      )

  override def guidance[I, O](declared: SearchOperations[I, O]): Option[Operation.Guidance] = declared match
    case Sources =>
      Some(
        Operation.Guidance(
          "Search the corpus. The SOURCE (paper/book) is the unit of every result: each hit lists the " +
            "findings that made it match (claim, place, period) and why it matched, so you can judge " +
            "relevance without opening it. Combine free text (`q`) with any filters: `tag` (ALL " +
            "must be present), `author`/`place` (any of), `topic` (all), `status`, publication years " +
            "(`yearFrom`/`yearTo`), deep-time overlap (`from`/`to`, signed years — BCE is negative, so " +
            "1200 BCE is -1200), a lon/lat box and `goal` (only the sources linked to that goal). " +
            "A source matches a period/box/place through its own " +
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
            "Narrow `from`/`to` or `place` to one bucket and ask again to drill into it. What the filter " +
            "selects but has no date at all is left out of the buckets and the tree, and counted in `undated`."
        )
      )
    case Quick | Feed => None

  def operation[I, O](declared: SearchOperations[I, O]): Operation[I, O] = declared match
    case Sources =>
      Operation(
        id = Operation.Id("search"),
        summary = Operation.Summary("the sources a filter selects, with the findings that matched and why"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .pair(
              asked,
              Input.query(
                query[Option[Search.Verbose]]("verbose")
                  .description("Include snippets, summaries and findings (default: true)")
              )
            )
            .at("api", "sources"),
          Output.body(Operation.json[Search.Found])
        )
      )
    case Quick =>
      Operation(
        id = Operation.Id("quick_search"),
        summary = Operation.Summary("the sources a text query finds, without the reasons, for the search box"),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("the page's search box asks it; an agent and the command line search with search")
        ),
        exchange = Exchange.get(
          Input
            .pair(Input.query(query[Option[Search.Words]]("q")), Input.query(query[Option[Search.Count]]("limit")))
            .at("api", "search"),
          Output.body(Operation.json[Vector[Search.Listed]](using listedCodec, listedShape))
        )
      )
    case Feed =>
      Operation(
        id = Operation.Id("findings"),
        summary = Operation.Summary("the findings a filter selects, as map points, earliest first"),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("the map asks it; an agent and the command line page the same findings with geo_when")
        ),
        exchange = Exchange.get(
          spotted.at("api", "findings"),
          Output.body(Operation.json[Vector[Spot]](using spotsCodec, spotsShape))
        )
      )
    case Spots =>
      Operation(
        id = Operation.Id("geo_when"),
        summary = Operation.Summary("a page of the findings a filter selects, earliest first, with the total"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(spotted.at("api", "findings", "page"), Output.body(Operation.json[Spot.Page]))
      )
    case Labels =>
      Operation(
        id = Operation.Id("facets"),
        summary = Operation.Summary("the values of one field, with how many of the filter's sources each leaves"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          faceted.at("api", "facets"),
          Output.body(Operation.json[Vector[Facet]](using facetsCodec, facetsShape))
        )
      )
    case Timeline =>
      Operation(
        id = Operation.Id("histogram"),
        summary = Operation.Summary("how many of the filter's sources or findings each time bucket of a window holds"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(binned.at("api", "aggregate"), Output.body(Operation.json[Histogram]))
      )
