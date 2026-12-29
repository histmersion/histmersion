package com.histmersion
package domain.library.agents

import api.kernel.Markdown
import api.library.LibraryOperations
import api.library.acquisition.{DiscoveryOperations, Requested}
import api.library.agents.LibraryToolInput
import api.library.citations.Edge
import api.library.query.Query as WireQuery
import api.library.search.{Facet, Search as WireSearch, SearchOperations}
import api.library.sources.{Passages as WirePassages, View}
import domain.automation.agents.{AgentTool, ToolResultCap}
import domain.automation.agents.AgentTool.Contribution
import domain.kernel.problem.Problems
import domain.library.{LibraryControllers, QueryControllers, SearchControllers}
import domain.library.acquisition.DiscoveryControllers
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class LibraryAgentTools(
    library: LibraryControllers,
    search: SearchControllers,
    query: QueryControllers,
    discovery: DiscoveryControllers^,
    caps: Live[ToolResultCap]
) extends SharedCapability:
  import LibraryAgentTools.*

  val getSource: Contribution^{discovery} = new Read[AgentTool.GetSource, LibraryToolInput.GetSource](
    Contribution.Description(
      "Read one source by citekey: its summary, findings and notes, or the part `section` names."
    ),
    caps
  ):
    def answered(asked: LibraryToolInput.GetSource, cap: ToolResultCap): Either[Problems, Markdown] =
      section(asked).flatMap(chosen =>
        library.view(
          asked.citekey,
          View.FullText(literal = false),
          chosen,
          asked.heading,
          asked.offset,
          cap.body(asked.chars.map(ToolResultCap.Chars.lift.carried(_))).map(View.Length.lift.carried(_))
        )
      )

    def shaped(
        answer: Contribution.Answer,
        asked: LibraryToolInput.GetSource,
        cap: ToolResultCap
    ): Contribution.Answer =
      section(asked).toOption.flatten match
        case None | Some(View.Section.All) => cap.source(answer)
        case Some(View.Section.Body)       =>
          cap.capped(
            answer,
            ToolResultCap.Hint("read on with get_source section=\"body\" offset=… chars=…; a word: passages")
          )
        case Some(View.Section.Toc) => cap.capped(answer, ToolResultCap.Hint("read one part with get_source heading=…"))
        case Some(View.Section.Summary | View.Section.Findings | View.Section.Notes) =>
          cap.plain(answer, ToolResultCap.Hint("a word in the source: passages"))

  val passages: Contribution^{discovery} = new Read[AgentTool.Passages, LibraryToolInput.Passages](
    Contribution.Description(
      "Find a word or quotation in ONE source's full text: the passages around each match (in **bold**), each with its body `offset` (get_source reads on from it) and heading. Literal, case- and accent-insensitive."
    ),
    caps
  ):
    def shaped(answer: Contribution.Answer, asked: LibraryToolInput.Passages, cap: ToolResultCap): Contribution.Answer =
      cap.capped(
        answer,
        ToolResultCap.Hint("ask for fewer passages (`limit`), less `context`, or a more specific query")
      )

    def answered(asked: LibraryToolInput.Passages, cap: ToolResultCap): Either[Problems, Markdown] =
      val input = (
        asked.citekey,
        asked.query,
        asked.regex.getOrElse(WirePassages.Regex(literal = false)),
        asked.limit,
        asked.context
      )
      library
        .passages(input._1, input._2, input._3, input._4, input._5)
        .map(LibraryOperations.markdown(LibraryOperations.ShowPassages, input, _))

  val searched: Contribution^{discovery} = new Read[AgentTool.Search, LibraryToolInput.Search](
    Contribution.Description("Search the corpus: sources, compact, with the findings that matched."),
    caps
  ):
    def answered(asked: LibraryToolInput.Search, cap: ToolResultCap): Either[Problems, Markdown] =
      val input = (filter(asked), Some(WireSearch.Verbose(literal = false)))
      search.sources(input._1).map(SearchOperations.markdown(SearchOperations.Sources, input, _))

    def shaped(answer: Contribution.Answer, asked: LibraryToolInput.Search, cap: ToolResultCap): Contribution.Answer =
      cap.plain(answer, ToolResultCap.Hint("ask for fewer results (`limit`) or narrow the filters"))

  val facets: Contribution^{discovery} = new Read[AgentTool.Facets, LibraryToolInput.Facets](
    Contribution.Description(
      "The existing values of one field, with source counts — pick from them instead of inventing new ones."
    ),
    caps
  ):
    def answered(asked: LibraryToolInput.Facets, cap: ToolResultCap): Either[Problems, Markdown] =
      val input = Facet.Asked(asked.field, asked.prefix, unfiltered)
      search.facets(input).map(SearchOperations.markdown(SearchOperations.Labels, input, _))

    def shaped(answer: Contribution.Answer, asked: LibraryToolInput.Facets, cap: ToolResultCap): Contribution.Answer =
      cap.capped(answer, ToolResultCap.Hint("narrow it with `prefix`"))

  val neighbors: Contribution^{discovery} = new Read[AgentTool.Neighbors, LibraryToolInput.Neighbors](
    Contribution.Description(
      "A source's typed edges in and out, with each neighbour's status. No edge is NOT evidence of agreement."
    ),
    caps
  ):
    def answered(asked: LibraryToolInput.Neighbors, cap: ToolResultCap): Either[Problems, Markdown] =
      kinds(asked.kinds.getOrElse(Vector.empty)).flatMap(chosen =>
        val input = (asked.citekey, chosen)
        library.neighbors(input._1, input._2).map(LibraryOperations.markdown(LibraryOperations.Neighbors, input, _))
      )

    def shaped(
        answer: Contribution.Answer,
        asked: LibraryToolInput.Neighbors,
        cap: ToolResultCap
    ): Contribution.Answer =
      cap.capped(answer, ToolResultCap.Hint("ask for one edge kind (`kinds`)"))

  val queried: Contribution^{discovery} = new Read[AgentTool.Query, LibraryToolInput.Query](
    Contribution.Description(
      "One read-only SQL SELECT on the corpus database (Postgres) — e.g. every cited source's status at once."
    ),
    caps
  ):
    def answered(asked: LibraryToolInput.Query, cap: ToolResultCap): Either[Problems, Markdown] =
      val input = WireQuery.Asked(asked.sql)
      query.run(input).map(answer => rowsShown(answer, cap))

    def shaped(answer: Contribution.Answer, asked: LibraryToolInput.Query, cap: ToolResultCap): Contribution.Answer =
      cap.capped(answer, ToolResultCap.Hint("select fewer columns or rows (`WHERE … IN (…)`, `LIMIT`)"))

  val followups: Contribution^{discovery} = new Read[AgentTool.Followups, LibraryToolInput.Followups](
    Contribution.Description(
      "The papers citing a source, each with its citation intents and a proposed edge kind — critiques the article may ignore."
    ),
    caps
  ):
    def shaped(
        answer: Contribution.Answer,
        asked: LibraryToolInput.Followups,
        cap: ToolResultCap
    ): Contribution.Answer =
      cap.capped(answer, ToolResultCap.Hint("ask for fewer papers (`limit`) or recent ones (`since`)"))

    def answered(asked: LibraryToolInput.Followups, cap: ToolResultCap): Either[Problems, Markdown] =
      val input = Requested.Followups(asked.id, asked.since, asked.limit, apply = None)
      discovery
        .proposed(asked.id, asked.since, asked.limit)
        .map(DiscoveryOperations.markdown(DiscoveryOperations.Followups, input, _))

object LibraryAgentTools:
  abstract private class Read[T <: AgentTool, A](
      val description: Contribution.Description,
      caps: Live[ToolResultCap]
  )(using
      AgentTool.Named[T],
      JsonValueCodec[A],
      KindlingsSchema[A]
  ) extends Contribution.Of[T]:
    def answered(asked: A, cap: ToolResultCap): Either[Problems, Markdown]
    def shaped(answer: Contribution.Answer, asked: A, cap: ToolResultCap): Contribution.Answer

    final def inputSchema: Contribution.Schema =
      Contribution.Schema.lift.carried(ToolInput.of[A])

    final override def modelSchema: Contribution.Schema =
      Contribution.Schema.lift.carried(ToolInput.document(summon[KindlingsSchema[A]].schema))

    final def reads: Set[Contribution.Read] = Set(Contribution.Read.Library)

    final def call(arguments: Contribution.Arguments)(using
        AgentTool.Grant[T]
    ): Either[Problems, Contribution.Answer] =
      val cap = caps.current
      ToolInput
        .read[A](arguments.shown)
        .flatMap(asked => answered(asked, cap).map(text => shaped(Contribution.Answer.lift.carried(text), asked, cap)))

  private type Shown = Shown.T
  private object Shown extends Newtype[Int, Pure]:
    private[LibraryAgentTools] def of(rows: Int): Shown = carry(rows)

  private[agents] def rowsShown(answer: WireQuery, cap: ToolResultCap): Markdown =
    val kept = cap.rows(answer.rows)
    if kept.size == answer.rows.size then WireQuery.markdown(answer)
    else
      val shown = WireQuery(
        columns = answer.columns,
        rows = kept,
        rowCount = WireQuery.Count.lift.carried(Shown.of(kept.size)),
        truncated = WireQuery.Truncated.truncated,
        elapsedMs = answer.elapsedMs
      )
      val more = if answer.truncated == WireQuery.Truncated.truncated then "+" else ""
      Markdown.lines(
        Vector(
          WireQuery.markdown(shown).shown,
          "",
          s"_…${(answer.rows.size - kept.size).toString}$more more rows not shown — select only the rows you need " +
            "(`WHERE citekey IN (…)`, `LIMIT`), never a whole table_"
        )
      )

  private def section(asked: LibraryToolInput.GetSource): Either[Problems, Option[View.Section]] =
    asked.section.map(_.shown.trim).filter(_.nonEmpty) match
      case Some(word) =>
        ToolInput
          .word[View.Section](word)
          .map(Some(_))
          .toRight(NonEmptyVector.one(LibraryControllers.Problem.Malformed(LibraryToolInput.Section.typeName)))
      case None =>
        Right(
          Option.when(asked.offset.isDefined || asked.chars.isDefined || asked.heading.isDefined)(View.Section.Body)
        )

  private def kinds(asked: Vector[LibraryToolInput.Kind]): Either[Problems, List[Edge.Kind]] =
    asked.foldLeft[Either[Problems, List[Edge.Kind]]](Right(Nil))((chosen, kind) =>
      chosen.flatMap(listed =>
        ToolInput
          .word[Edge.Kind](kind.shown)
          .map(listed :+ _)
          .toRight(NonEmptyVector.one(LibraryControllers.Problem.Malformed(LibraryToolInput.Kind.typeName)))
      )
    )

  private def filter(asked: LibraryToolInput.Search): WireSearch.Asked =
    WireSearch.Asked(
      q = asked.query,
      tag = asked.tags.fold(Nil)(_.toList),
      author = asked.authors.fold(Nil)(_.toList),
      place = Nil,
      topic = asked.topics.fold(Nil)(_.toList),
      status = asked.status.fold(Nil)(_.toList),
      yearFrom = None,
      yearTo = None,
      from = asked.from,
      to = asked.to,
      minLon = None,
      minLat = None,
      maxLon = None,
      maxLat = None,
      sort = asked.sort,
      limit = asked.limit,
      offset = asked.offset,
      title = None,
      goal = None
    )

  private def unfiltered: WireSearch.Asked =
    filter(
      LibraryToolInput.Search(
        query = None,
        topics = None,
        tags = None,
        authors = None,
        status = None,
        from = None,
        to = None,
        sort = None,
        limit = None,
        offset = None
      )
    )
