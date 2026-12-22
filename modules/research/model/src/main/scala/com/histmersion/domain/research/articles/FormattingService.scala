package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.formatting.Format
import domain.library.sources.SourceService
import util.nonempty.NonEmptyVector

import java.time.Clock

trait FormattingService:
  def issues(body: Article.Body, summary: Option[Article.Summary]): Either[Problems, Vector[Format.Issue]]
  def strict(body: Article.Body, summary: Option[Article.Summary]): Either[Problems, Unit]
  def repaired(article: Article, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, FormattingService.Repaired]
  def unsaved(
      text: Format.Text,
      field: Format.Field,
      repair: FormattingService.Repair
  ): Either[Problems, FormattingService.Unsaved]

object FormattingService:
  final case class Site(articles: ArticleService, sources: SourceService, parser: Format.Parser, clock: Clock)

  final case class Done(field: Format.Field, applied: Format.Applied) derives CanEqual

  final case class Repaired(article: Article, done: Vector[Done], issues: Vector[Format.Issue])

  enum Repair derives CanEqual:
    case Report, Fix

  final case class Unsaved(text: Format.Text, done: Vector[Done], issues: Vector[Format.Issue])

  def apply(site: Site): FormattingService = Implementation(site)

  final private class Implementation(site: Site) extends FormattingService:
    def issues(body: Article.Body, summary: Option[Article.Summary]): Either[Problems, Vector[Format.Issue]] =
      checked(site, body, summary)
    def strict(body: Article.Body, summary: Option[Article.Summary]): Either[Problems, Unit] =
      refused(site, body, summary)
    def repaired(article: Article, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Repaired] =
      repairing(site, article, creator)
    def unsaved(text: Format.Text, field: Format.Field, repair: Repair): Either[Problems, Unsaved] =
      unsavedIn(site, text, field, repair)

  final class InMemory(site: Site) extends FormattingService:
    def issues(body: Article.Body, summary: Option[Article.Summary]): Either[Problems, Vector[Format.Issue]] =
      checked(site, body, summary)
    def strict(body: Article.Body, summary: Option[Article.Summary]): Either[Problems, Unit] =
      refused(site, body, summary)
    def repaired(article: Article, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Repaired] =
      repairing(site, article, creator)
    def unsaved(text: Format.Text, field: Format.Field, repair: Repair): Either[Problems, Unsaved] =
      unsavedIn(site, text, field, repair)

  private def unsavedIn(site: Site, text: Format.Text, field: Format.Field, repair: Repair): Either[Problems, Unsaved] =
    val purpose = field match
      case Format.Field.Body                         => Format.Purpose.Article
      case Format.Field.Summary | Format.Field.Notes => Format.Purpose.Source
    val repaired = repair match
      case Repair.Fix =>
        Format.Text.fixed(text, field, site.parser, Format.Context(purpose = purpose, resolved = None, citekeys = None))
      case Repair.Report => Format.Fixed(text, Vector.empty)
    resolved(site, Vector(repaired.text)).map { found =>
      Unsaved(
        text = repaired.text,
        done = repaired.applied.map(Done(field, _)),
        issues = Format.Text.checked(
          repaired.text,
          field,
          site.parser,
          Format.Context(purpose = purpose, resolved = Some(found.names), citekeys = Some(found.citekeys))
        )
      )
    }

  final private case class Resolved(names: Set[Format.Text], citekeys: Set[Format.Text])

  private def resolved(site: Site, texts: Vector[Format.Text]): Either[Problems, Resolved] =
    val names = Format.Text.lookups(texts)
    val citekeys = names.flatMap(name => Citekey.lift.parsed(name).toOption)
    val slugs = names.flatMap(name => Slug.lift.parsed(name).toOption)
    for
      linked <- site.sources.linked(citekeys)
      known <-
        if slugs.isEmpty then Right(Article.Known(articles = Vector.empty, aliases = Map.empty))
        else site.articles.known(slugs, Set.empty)
    yield
      val stored = known.articles.map(_.slug).toSet
      val sourced = linked.keySet.map(Format.Text.lift.carried(_))
      val articles = slugs.filter(slug => stored.contains(slug) || known.aliases.contains(slug))
      Resolved(names = sourced ++ articles.map(Format.Text.lift.carried(_)), citekeys = sourced)

  private def checked(
      site: Site,
      body: Article.Body,
      summary: Option[Article.Summary]
  ): Either[Problems, Vector[Format.Issue]] =
    val written = Format.Text.lift.carried(body)
    val summarised = summary.map(Format.Text.lift.carried(_))
    resolved(site, written +: summarised.toVector).map { found =>
      def context(purpose: Format.Purpose): Format.Context =
        Format.Context(purpose = purpose, resolved = Some(found.names), citekeys = Some(found.citekeys))
      Format.Text.checked(written, Format.Field.Body, site.parser, context(Format.Purpose.Article)) ++
        summarised.toVector.flatMap(text =>
          Format.Text.checked(text, Format.Field.Summary, site.parser, context(Format.Purpose.Source))
        )
    }

  private def refused(site: Site, body: Article.Body, summary: Option[Article.Summary]): Either[Problems, Unit] =
    checked(site, body, summary).flatMap(found =>
      NonEmptyVector
        .from(found.filter(_.severity == Format.Severity.Error))
        .map(errors => NonEmptyVector.one(Format.Refused(errors)))
        .toLeft(())
    )

  private def repairing(site: Site, article: Article, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Repaired] =
    val body = Format.Text.fixed(
      Format.Text.lift.carried(article.body),
      Format.Field.Body,
      site.parser,
      Format.Context.article
    )
    val summary = article.summary.map(text =>
      Format.Text.fixed(Format.Text.lift.carried(text), Format.Field.Summary, site.parser, Format.Context.source)
    )
    val done = body.applied.map(Done(Format.Field.Body, _)) ++
      summary.toVector.flatMap(_.applied.map(Done(Format.Field.Summary, _)))
    for
      written <-
        if done.isEmpty then Right(article)
        else
          rewritten(
            site,
            article,
            if body.applied.isEmpty then article.body else Article.Body.lift.carried(body.text),
            summary
              .filter(_.applied.nonEmpty)
              .map(fixed => Article.Summary.lift.carried(fixed.text))
              .orElse(
                article.summary
              ),
            creator
          )
      found <- checked(site, written.body, written.summary)
    yield Repaired(article = written, done = done, issues = found)

  private def rewritten(
      site: Site,
      article: Article,
      body: Article.Body,
      summary: Option[Article.Summary],
      creator: Creator
  )(using Granted.ResearchWrite): Either[Problems, Article] =
    Article.Rewrite
      .relinked(site.sources, article, body, summary, Article.Time.of(site.clock))
      .flatMap(site.articles.rewritten(_, creator))
