package com.histmersion
package domain.library.agents

import api.kernel.Markdown
import api.library.LibraryOperations
import api.library.acquisition.{DiscoveryOperations, Requested}
import api.library.agents.AgentInput
import api.library.citations.Edge
import api.library.query.{Query as WireQuery, QueryOperations}
import api.library.search.{Facet, Search as WireSearch, SearchOperations}
import api.library.sources.{Passages as WirePassages, View}
import domain.automation.agents.AgentTool
import domain.automation.agents.AgentTool.Contribution
import domain.kernel.problem.Problems
import domain.library.{LibraryControllers, QueryControllers, SearchControllers}
import domain.library.acquisition.DiscoveryControllers
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

import scala.caps.SharedCapability

final class LibraryAgentTools(
    library: LibraryControllers,
    search: SearchControllers,
    query: QueryControllers,
    discovery: DiscoveryControllers^
) extends SharedCapability:
  import LibraryAgentTools.*

  val getSource: Contribution^{discovery} = new Read[AgentTool.GetSource, AgentInput.GetSource](
    Contribution.Description(
      "Read one source by citekey: its summary, findings and notes, or the part `section` names."
    )
  ):
    def answered(asked: AgentInput.GetSource): Either[Problems, Markdown] =
      section(asked).flatMap(chosen =>
        library.view(asked.citekey, View.FullText(literal = false), chosen, asked.heading, asked.offset, asked.chars)
      )

  val passages: Contribution^{discovery} = new Read[AgentTool.Passages, AgentInput.Passages](
    Contribution.Description(
      "Find a word or quotation in ONE source's full text: the passages around each match (in **bold**), each with its body `offset` (get_source reads on from it) and heading. Literal, case- and accent-insensitive."
    )
  ):
    def answered(asked: AgentInput.Passages): Either[Problems, Markdown] =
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

  val searched: Contribution^{discovery} = new Read[AgentTool.Search, AgentInput.Search](
    Contribution.Description("Search the corpus: sources, compact, with the findings that matched.")
  ):
    def answered(asked: AgentInput.Search): Either[Problems, Markdown] =
      val input = (filter(asked), Some(WireSearch.Verbose(literal = false)))
      search.sources(input._1).map(SearchOperations.markdown(SearchOperations.Sources, input, _))

  val facets: Contribution^{discovery} = new Read[AgentTool.Facets, AgentInput.Facets](
    Contribution.Description(
      "The existing values of one field, with source counts — pick from them instead of inventing new ones."
    )
  ):
    def answered(asked: AgentInput.Facets): Either[Problems, Markdown] =
      val input = Facet.Asked(asked.field, asked.prefix, unfiltered)
      search.facets(input).map(SearchOperations.markdown(SearchOperations.Labels, input, _))

  val neighbors: Contribution^{discovery} = new Read[AgentTool.Neighbors, AgentInput.Neighbors](
    Contribution.Description(
      "A source's typed edges in and out, with each neighbour's status. No edge is NOT evidence of agreement."
    )
  ):
    def answered(asked: AgentInput.Neighbors): Either[Problems, Markdown] =
      kinds(asked.kinds.getOrElse(Vector.empty)).flatMap(chosen =>
        val input = (asked.citekey, chosen)
        library.neighbors(input._1, input._2).map(LibraryOperations.markdown(LibraryOperations.Neighbors, input, _))
      )

  val queried: Contribution^{discovery} = new Read[AgentTool.Query, AgentInput.Query](
    Contribution.Description(
      "One read-only SQL SELECT on the corpus database (Postgres) — e.g. every cited source's status at once."
    )
  ):
    def answered(asked: AgentInput.Query): Either[Problems, Markdown] =
      val input = WireQuery.Asked(asked.sql)
      query.run(input).map(QueryOperations.markdown(QueryOperations.Run, input, _))

  val followups: Contribution^{discovery} = new Read[AgentTool.Followups, AgentInput.Followups](
    Contribution.Description(
      "The papers citing a source, each with its citation intents and a proposed edge kind — critiques the article may ignore."
    )
  ):
    def answered(asked: AgentInput.Followups): Either[Problems, Markdown] =
      val input = Requested.Followups(asked.id, asked.since, asked.limit, apply = None)
      discovery
        .proposed(asked.id, asked.since, asked.limit)
        .map(DiscoveryOperations.markdown(DiscoveryOperations.Followups, input, _))

object LibraryAgentTools:
  abstract private class Read[T <: AgentTool, A](val description: Contribution.Description)(using
      AgentTool.Named[T],
      JsonValueCodec[A],
      KindlingsSchema[A]
  ) extends Contribution.Of[T]:
    def answered(asked: A): Either[Problems, Markdown]

    final def inputSchema: Contribution.Schema =
      Contribution.Schema.lift.carried(ToolInput.of(summon[KindlingsSchema[A]].schema))

    final def reads: Set[Contribution.Read] = Set(Contribution.Read.Library)

    final def call(arguments: Contribution.Arguments)(using
        AgentTool.Grant[T]
    ): Either[Problems, Contribution.Answer] =
      ToolInput.read[A](arguments.shown).flatMap(answered).map(Contribution.Answer.lift.carried(_))

  private def section(asked: AgentInput.GetSource): Either[Problems, Option[View.Section]] =
    asked.section.map(_.shown.trim).filter(_.nonEmpty) match
      case Some(word) =>
        ToolInput
          .word[View.Section](word)
          .map(Some(_))
          .toRight(NonEmptyVector.one(LibraryControllers.Problem.Malformed(AgentInput.Section.typeName)))
      case None =>
        Right(
          Option.when(asked.offset.isDefined || asked.chars.isDefined || asked.heading.isDefined)(View.Section.Body)
        )

  private def kinds(asked: Vector[AgentInput.Kind]): Either[Problems, List[Edge.Kind]] =
    asked.foldLeft[Either[Problems, List[Edge.Kind]]](Right(Nil))((chosen, kind) =>
      chosen.flatMap(listed =>
        ToolInput
          .word[Edge.Kind](kind.shown)
          .map(listed :+ _)
          .toRight(NonEmptyVector.one(LibraryControllers.Problem.Malformed(AgentInput.Kind.typeName)))
      )
    )

  private def filter(asked: AgentInput.Search): WireSearch.Asked =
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
      title = None
    )

  private def unfiltered: WireSearch.Asked =
    filter(
      AgentInput.Search(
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
