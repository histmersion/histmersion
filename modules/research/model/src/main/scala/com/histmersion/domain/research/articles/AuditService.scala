package com.histmersion
package domain.research.articles

import domain.kernel.grant.Granted
import domain.kernel.problem.{Problem, Problems}
import domain.library.Citekey
import domain.library.checks.Check
import domain.library.citations.{CitationService, Cited}
import domain.library.formatting.Format
import domain.library.sources.{Source, SourceService}

import java.time.Clock

import scala.annotation.tailrec

trait AuditService:
  def report(rules: Vector[Audit.Rule]): Either[Problems, Vector[Audit]]
  def fix(named: Vector[Audit.Rule])(using Granted.ResearchRepair): Either[Problems, Vector[Audit.Fixed]]

object AuditService:
  final case class Site(
      articles: ArticleService,
      sources: SourceService,
      citations: CitationService,
      parser: Format.Parser,
      least: Article.Summary.Chars,
      clock: Clock
  )

  def apply(site: Site): AuditService = Implementation(site)

  final private class Implementation(site: Site) extends AuditService:
    def report(rules: Vector[Audit.Rule]): Either[Problems, Vector[Audit]] = reported(site, rules)
    def fix(named: Vector[Audit.Rule])(using Granted.ResearchRepair): Either[Problems, Vector[Audit.Fixed]] =
      fixed(site, named)

  final class InMemory(site: Site) extends AuditService:
    def report(rules: Vector[Audit.Rule]): Either[Problems, Vector[Audit]] = reported(site, rules)
    def fix(named: Vector[Audit.Rule])(using Granted.ResearchRepair): Either[Problems, Vector[Audit.Fixed]] =
      fixed(site, named)

  private def reported(site: Site, rules: Vector[Audit.Rule]): Either[Problems, Vector[Audit]] =
    if rules.isEmpty then Right(Vector.empty) else corpus(site).map(read => rules.map(read.audited))

  private def fixed(site: Site, named: Vector[Audit.Rule])(using
      Granted.ResearchRepair
  ): Either[Problems, Vector[Audit.Fixed]] =
    val chosen = Audit.Fix.chosen(named)
    @tailrec
    def loop(
        read: Audit.Corpus,
        rest: List[Audit.Fix],
        done: Vector[Audit.Fixed]
    ): Either[Problems, Vector[Audit.Fixed]] =
      rest match
        case Nil         => Right(done)
        case fix :: more =>
          repaired(site, read, fix.repair) match
            case Right(fixed)   => loop(read, more, done :+ fixed)
            case Left(problems) => Left(problems)
    if chosen.isEmpty then Right(Vector.empty) else corpus(site).flatMap(loop(_, chosen.toList, Vector.empty))

  private def repaired(site: Site, read: Audit.Corpus, repair: Audit.Repair)(using
      Granted.ResearchRepair
  ): Either[Problems, Audit.Fixed] =
    repair match
      case Audit.Repair.CritiquePairing =>
        val planned = read.articles.flatMap { article =>
          val repair = read.pairing(article).repaired(article.body)
          Option.when(repair.applied.nonEmpty)((article, repair))
        }
        paired(site, planned.toList, citations = 0, articles = 0).map((citations, articles) =>
          Audit.Fixed.Paired(citations = Audit.Count.of(citations), articles = Audit.Count.of(articles))
        )

  @tailrec
  private def paired(
      site: Site,
      planned: List[(Article, Pairing.Repair)],
      citations: Int,
      articles: Int
  )(using Granted.ResearchRepair): Either[Problems, (Int, Int)] =
    planned match
      case Nil                       => Right((citations, articles))
      case (article, repair) :: rest =>
        val written = Article.Rewrite
          .relinked(site.sources, article, repair.body, article.summary, Article.Time.of(site.clock))
          .flatMap(site.articles.rewritten(_, Check.fixer))
        written match
          case Right(_) =>
            paired(site, rest, citations = citations + repair.applied.size, articles = articles + 1)
          case Left(problems) if problems.toVector.forall(lost) =>
            paired(site, rest, citations = citations, articles = articles)
          case Left(problems) => Left(problems)

  private def lost(problem: Problem): Boolean = problem match
    case Article.Problem.Stale(_, _) | Article.Problem.Missing(_) => true
    case _                                                        => false

  private def corpus(site: Site): Either[Problems, Audit.Corpus] =
    for
      articles <- site.articles.every
      linked <- site.sources.linked(articles.flatMap(_.body.targets.flatMap(_.citekey)).toSet)
      cited = articles
        .flatMap(_.body.withoutNotUsed.targets.flatMap(target => target.citekey.flatMap(linked.get)))
        .toSet
      edges <- if cited.isEmpty then Right(Vector.empty[Cited.Graph.Link]) else site.citations.disagreeing(cited)
      ends <- known(site.sources, edges.flatMap(edge => Vector(edge.from, edge.to)).toSet)
      stored <- citekeys(site.sources, articles)
    yield Audit.Corpus(
      articles = articles,
      linked = linked,
      stored = stored,
      edges = edges,
      works = ends.map(source => source.citekey -> Pairing.Work.of(source)).toMap,
      parser = site.parser,
      least = site.least
    )

  private def known(sources: SourceService, citekeys: Set[Citekey]): Either[Problems, Vector[Source]] =
    if citekeys.isEmpty then Right(Vector.empty) else sources.known(citekeys, Set.empty).map(_.sources)

  private def citekeys(sources: SourceService, articles: Vector[Article]): Either[Problems, Set[Format.Text]] =
    val asked = Format.Text
      .lookups(
        articles.flatMap(article =>
          Format.Text.lift.carried(article.body) +: article.summary.map(Format.Text.lift.carried(_)).toVector
        )
      )
      .flatMap(name => Citekey.lift.parsed(name).toOption)
    known(sources, asked).map(found =>
      found.map(_.citekey).filter(asked.contains).map(Format.Text.lift.carried(_)).toSet
    )
