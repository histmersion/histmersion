package com.histmersion.domain.research.articles.review

import com.histmersion.domain.automation.subjects.{Goal, Item, Subject, SubjectService}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.research.articles.{Article, ArticleService, Slug}
import com.histmersion.util.nonempty.NonEmptyVector

trait ReviewService:
  def review(slug: Slug): Either[Problems, Review]
  def badges(slugs: Set[Slug]): Either[Problems, Map[Slug, Review.Badge]]

object ReviewService:
  final case class Site(articles: ArticleService, ledgers: LedgerService, automation: SubjectService)

  def apply(site: Site): ReviewService = Implementation(site)

  final private class Implementation(site: Site) extends ReviewService:
    def review(slug: Slug): Either[Problems, Review] = reviewed(site, slug)
    def badges(slugs: Set[Slug]): Either[Problems, Map[Slug, Review.Badge]] = badged(site, slugs)

  final class InMemory(site: Site) extends ReviewService:
    def review(slug: Slug): Either[Problems, Review] = reviewed(site, slug)
    def badges(slugs: Set[Slug]): Either[Problems, Map[Slug, Review.Badge]] = badged(site, slugs)

  final private case class Read(
      items: Map[Slug, Item],
      ledgers: Map[Slug, Ledger],
      facts: Map[Slug, Review.Facts]
  )

  private def read(site: Site, slugs: Set[Slug]): Either[Problems, Read] =
    val subjects = slugs.map(slug => slug -> Subject.lift.carried(slug)).toMap
    def bySlug[A](found: Map[Subject, A]): Map[Slug, A] =
      subjects.flatMap((slug, subject) => found.get(subject).map(slug -> _))
    for
      items <- site.automation.items(Review.manager, Review.kind, subjects.values.toSet).map(bySlug)
      active = items.values.filter(_.status == Item.Status.Active).flatMap(_.run).toSet
      rounds <- site.automation.rounds(active)
      waiting <- site.automation.waiting(Review.Waiting.kinds, subjects.values.toSet).map(bySlug)
      ledgers <- site.ledgers.ledgers(slugs)
    yield Read(
      items = items,
      ledgers = ledgers,
      facts = slugs
        .map(slug =>
          val item = items.get(slug)
          slug -> Review.Facts(
            item = item,
            ledger = ledgers.get(slug).map(Review.Counts.of),
            round = item.filter(_.status == Item.Status.Active).flatMap(_.run).flatMap(rounds.get),
            waiting = waiting.getOrElse(slug, Vector.empty)
          )
        )
        .toMap
    )

  private def badged(site: Site, slugs: Set[Slug]): Either[Problems, Map[Slug, Review.Badge]] =
    if slugs.isEmpty then Right(Map.empty)
    else read(site, slugs).map(found => found.facts.map((slug, facts) => slug -> Review.Badge.of(facts)))

  private def reviewed(site: Site, asked: Slug): Either[Problems, Review] =
    for
      slug <- site.articles.canonical(asked)
      known <- site.articles.known(Set(slug), Set.empty)
      _ <- known.articles.find(_.slug == slug).toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(asked)))
      found <- read(site, Set(slug))
      ledger = found.ledgers.get(slug)
      starts <- site.automation.starts(ledger.fold(Set.empty)(_.runs.toSet))
      goals <- site.automation.goals(Goal.Link.Kind.Article, Set(Subject.lift.carried(slug)))
      facts = found.facts.getOrElse(slug, Review.Facts(None, None, None, Vector.empty))
    yield Review(
      slug = slug,
      badge = Review.Badge.of(facts),
      item = found.items.get(slug),
      rounds = ledger.fold(Vector.empty)(Review.history(_, starts)),
      goals = goals.values.toVector.flatten,
      approvals = facts.waiting
    )
