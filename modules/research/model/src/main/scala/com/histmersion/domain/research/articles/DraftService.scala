package com.histmersion
package domain.research.articles

import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService
import util.nonempty.NonEmptyVector

trait DraftService:
  def checked(slug: Slug, draft: Draft, kind: Option[Article.Kind.Word]): Either[Problems, Draft.Checked]

object DraftService:
  final case class Site(articles: ArticleService, sources: SourceService, formatting: FormattingService)

  def apply(site: Site): DraftService = Implementation(site)

  final private class Implementation(site: Site) extends DraftService:
    def checked(slug: Slug, draft: Draft, kind: Option[Article.Kind.Word]): Either[Problems, Draft.Checked] =
      checking(site, slug, draft, kind)

  final class InMemory(site: Site) extends DraftService:
    def checked(slug: Slug, draft: Draft, kind: Option[Article.Kind.Word]): Either[Problems, Draft.Checked] =
      checking(site, slug, draft, kind)

  private def checking(
      site: Site,
      slug: Slug,
      draft: Draft,
      kind: Option[Article.Kind.Word]
  ): Either[Problems, Draft.Checked] =
    for
      current <- site.articles.canonical(slug)
      stored <- site.articles.load(current)
      _ <- (draft, stored) match
        case (Draft.Edits(_), None)                          => Left(NonEmptyVector.one(Article.Problem.Missing(slug)))
        case (Draft.Edits(_), Some(_)) | (Draft.Whole(_), _) => Right(())
      before = stored.fold(Article.Body.lift.carried(Draft.Prose.blank))(_.body)
      corpus <- corpus(site, Draft.names(Draft.texts(before, draft)), Draft.sections(stored))
      applied = Draft.applied(before, draft, corpus)
      formattedBefore <- site.formatting.issues(applied.before, None)
      formattedAfter <- site.formatting.issues(applied.body, None)
    yield Draft.checked(
      slug = stored.fold(slug)(_.slug),
      kind = Draft.kind(kind, stored),
      applied = applied,
      corpus = corpus,
      formattedBefore = formattedBefore,
      formattedAfter = formattedAfter
    )

  private def corpus(site: Site, names: Set[Draft.Prose], sections: Draft.Sections): Either[Problems, Draft.Corpus] =
    val citekeys = names.flatMap(name => Citekey.lift.parsed(name).toOption)
    val slugs = names.flatMap(name => Slug.lift.parsed(name).toOption)
    for
      linked <- if citekeys.isEmpty then Right(Map.empty[Citekey, Citekey]) else site.sources.linked(citekeys)
      known <-
        if slugs.isEmpty then Right(Article.Known(articles = Vector.empty, aliases = Map.empty))
        else site.articles.known(slugs, Set.empty)
    yield
      val sourced = linked.keySet
      val articles = known.articles.map(_.slug).toSet ++ known.aliases.keySet
      val named = slugs.filter(slug => articles.contains(slug) || Citekey.lift.parsed(slug).toOption.exists(sourced))
      Draft.Corpus(sources = sourced, targets = named, sections = sections)
