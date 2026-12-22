package com.histmersion
package domain.library.page

import api.kernel.Html
import api.kernel.Markdown
import api.library.Citekey as WireCitekey
import api.library.citations.Edge as WireEdge
import api.library.sources.Source as WireSource
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.{Citekey, LibraryControllers}
import domain.library.citations.{CitationService, Edge, Neighbor}
import domain.library.findings.FindingService
import domain.library.formatting.{FormatControllers, MarkdownParser}
import domain.library.sources.{ArticleMentions, Source, SourceService}
import kernel.boundary.markdown.MarkdownHtml
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import scala.annotation.tailrec

final class SourcePages(
    sources: SourceService,
    findings: FindingService,
    citations: CitationService,
    prose: MarkdownHtml,
    resolver: Source.Doi.Resolver,
    images: Option[LibraryControllers.Images] = None
):
  import SourcePages.*

  def page(
      citekey: WireCitekey,
      full: SourcePage.Full,
      query: Option[SourcePage.Query]
  ): Either[Problems, SourcePages.Answer] =
    Citekey.lift
      .parsed(citekey)
      .left
      .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      .flatMap(asked =>
        sources.get(asked).flatMap { found =>
          if found.citekey != asked then Right(Answer.Moved(WireCitekey.lift.carried(found.citekey)))
          else shown(found, full, query.flatMap(_.asked))
        }
      )

  private def shown(found: Source, full: SourcePage.Full, query: Option[SourcePage.Query]): Either[Problems, Answer] =
    for
      listed <- findings.ofSource(found.citekey)
      neighbors <- citations.neighbors(found.citekey, Set.empty)
      cited <- all(neighbors)(citation)
      mentions <- sources.mentions(found.citekey)
      scan <- full match
        case SourcePage.Full.Full        => sources.scan(found.citekey)
        case SourcePage.Full.SummaryOnly => Right(None)
      formatting <- FormatControllers(sources, names => citations.articles(names), MarkdownParser.tables).shown(found)
      written = scan.filter(_.shown.trim.nonEmpty)
      lookup <- links(Vector(found.summary.map(_.shown), found.notes.map(_.shown), written.map(_.shown)).flatten)
    yield
      val text = full match
        case SourcePage.Full.SummaryOnly => SourcePage.Text.Hidden
        case SourcePage.Full.Full        =>
          written.fold(SourcePage.Text.Missing)(body =>
            val cleaned = SourcePage.Prose.lift.carried(body.cleaned(found.title))
            val absolute = images.fold(cleaned)(projection =>
              SourcePage.Prose.lift.carried(
                projection.absolute(WireCitekey.lift.carried(found.citekey), Markdown.lift.carried(cleaned))
              )
            )
            SourcePage.Text.Shown(absolute)
          )
      val page = SourcePage(
        source = LibraryControllers.wire(found, None),
        findings = listed.map(finding => LibraryControllers.wire(finding)),
        cites = cited.collect { case (Neighbor.Direction.Out, entry) => entry },
        citedBy = cited.collect { case (Neighbor.Direction.In, entry) => entry } ++ mentions.map(mentioned),
        text = text,
        query = query,
        formatting = formatting
      )
      Answer.Shown(
        title = WireSource.Title.lift.carried(found.title),
        body = SourcePage.highlighted(
          SourcePage.drawn(page, SourcePage.Rendering(prose = prose, resolver = resolver, links = lookup)),
          query
        )
      )

  private def citation(neighbor: Neighbor): Either[Problems, (Neighbor.Direction, Citation)] =
    val kind = LibraryControllers.wire(neighbor).kind
    neighbor.other match
      case Neighbor.Other.Listed(citekey, _, _) =>
        sources
          .get(citekey)
          .map(other => neighbor.direction -> Citation.ToSource(LibraryControllers.wire(other, None), kind))
      case Neighbor.Other.Written(name, title) =>
        Right(
          neighbor.direction -> Citation.ToArticle(
            slug = Linked.Slug.lift.carried(name),
            title = Linked.Title.lift.carried(title),
            kind = Some(kind)
          )
        )
      case Neighbor.Other.Unresolved(name) =>
        Right(neighbor.direction -> Citation.Unresolved(WireEdge.Name.lift.carried(name), kind))

  private def links(texts: Vector[String]): Either[Problems, Linked.Lookup] =
    val targets = Linked.targets(texts)
    val named = targets.flatMap(target => Citekey.lift.parsed(target).toOption.map(target -> _))
    for
      linked <- sources.linked(named.map((_, citekey) => citekey).toSet)
      listed <- all(named.flatMap((target, name) => linked.get(name).map(target -> _)))((target, citekey) =>
        sources.get(citekey) match
          case Right(source)                                       => Right(Some(target -> source))
          case Left(problems) if problems.toVector.forall(missing) => Right(None)
          case Left(problems)                                      => Left(problems)
      )
      sourced = listed.flatten.toMap
      titled <- citations.articles(targets.filterNot(sourced.contains).map(Edge.Name.lift.carried(_)).toSet)
    yield Linked.Lookup(
      sourced.view.mapValues(source => Linked.ToSource(LibraryControllers.wire(source, None))).toMap ++
        titled.map((name, title) =>
          Linked.Target.lift.carried(name) -> Linked.ToArticle(
            slug = Linked.Slug.lift.carried(name),
            title = Linked.Title.lift.carried(title)
          )
        )
    )

object SourcePages:
  enum Answer derives CanEqual:
    case Moved(citekey: WireCitekey)
    case Shown(title: WireSource.Title, body: Html)

  private def missing(problem: Problem): Boolean = problem.outcome == Outcome.NotFound

  private def mentioned(mention: ArticleMentions.Mention): Citation =
    Citation.ToArticle(
      slug = Linked.Slug.lift.carried(mention.slug),
      title =
        mention.title.fold(Linked.Title.lift.carried(SourcePage.Label.of(SourcePage.displayed(mention.slug.shown))))(
          Linked.Title.lift.carried(_)
        ),
      kind = None
    )

  private def all[A, B](items: Vector[A])(each: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    @tailrec def loop(rest: List[A], done: Vector[B]): Either[Problems, Vector[B]] = rest match
      case Nil          => Right(done)
      case head :: tail =>
        each(head) match
          case Left(problems) => Left(problems)
          case Right(one)     => loop(tail, done :+ one)
    loop(items.toList, Vector.empty)
