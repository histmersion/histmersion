package com.histmersion.domain.research.articles

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.{Origin, Record}
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant}

final case class Article(
    slug: Slug,
    uid: Id[Record],
    title: Article.Title,
    kind: Article.Kind,
    body: Article.Body,
    summary: Option[Article.Summary],
    tags: Vector[Article.Tag],
    regions: Vector[Article.Region],
    period: Option[Period],
    filter: Option[Article.Filter],
    reasons: Map[Article.Target, Article.Rationale],
    creator: Creator,
    origin: Id[Origin],
    created: Option[Article.Time],
    updated: Article.Time
)

object Article:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Body = Body.T
  object Body extends Newtype[String, Pure]

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type Target = Target.T
  object Target extends Newtype[String, Pure]:
    extension (target: Target) def citekey: Option[Citekey] = Citekey.lift.parsed(target).toOption

  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def of(clock: Clock): Time = carry(clock.instant())

  enum Kind derives CanEqual:
    case Concept, Myth, Culture, Region, Timeline, Report, Index

  final case class Filter(
      query: Option[Filter.Query],
      topics: Vector[Filter.Topic],
      tags: Vector[Tag],
      status: Vector[Filter.Status],
      places: Vector[Filter.Place],
      authors: Vector[Filter.Author],
      from: Option[Year],
      to: Option[Year],
      extraQueries: Vector[Filter.Query]
  )

  object Filter:
    type Query = Query.T
    object Query extends Newtype[String, Pure]

    type Topic = Topic.T
    object Topic extends Newtype[String, Pure]

    type Status = Status.T
    object Status extends Newtype[String, Pure]

    type Place = Place.T
    object Place extends Newtype[String, Pure]

    type Author = Author.T
    object Author extends Newtype[String, Pure]

  final case class Ref(slug: Slug, title: Title, summary: Option[Summary])

  final case class Link(from: Slug, kind: Link.Kind, target: Target)

  object Link:
    enum Kind derives CanEqual:
      case Article, Source

  final case class Backlink(slug: Slug, title: Title)

  final case class Cited(target: Target, source: Option[Source])

  object Cited:
    def of(targets: Vector[Target], known: Vector[Source]): Vector[Cited] =
      val stored = known.map(source => source.citekey -> source).toMap
      targets.map(target => Cited(target, target.citekey.flatMap(stored.get)))

  final case class Identity(slug: Slug, uid: Id[Record], title: Title)

  final case class Known(articles: Vector[Identity], aliases: Map[Slug, Slug])

  final case class Entry(slug: Slug, uid: Id[Record], title: Title, period: Option[Period])

  final case class Read(slugs: Set[Slug], uids: Set[Id[Record]])

  final case class View(article: Article, backlinks: Vector[Backlink], cited: Vector[Cited])

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(slug: Slug)

    def outcome: Outcome = this match
      case Missing(_) => Outcome.NotFound

  private[articles] trait Repository:
    def load(slug: Slug)(using ReadTx): Either[Problems, Option[Article]]
    def canonical(slug: Slug)(using ReadTx): Either[Problems, Slug]
    def slugs(using ReadTx): Either[Problems, Vector[Slug]]
    def refs(slugs: Set[Slug])(using ReadTx): Either[Problems, Vector[Ref]]
    def backlinks(target: Target, kind: Link.Kind)(using ReadTx): Either[Problems, Vector[Backlink]]
    def cites(slug: Slug)(using ReadTx): Either[Problems, Vector[Target]]
    def known(slugs: Set[Slug], uids: Set[Id[Record]])(using ReadTx): Either[Problems, Known]
    def unread(read: Read, page: Paging)(using ReadTx): Either[Problems, Paging.Paged[Entry]]
