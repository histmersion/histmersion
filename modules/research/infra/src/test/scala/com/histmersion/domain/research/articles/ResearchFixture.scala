package com.histmersion.domain.research.articles

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.util.identity.{Origin, Record}
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import munit.Assertions.fail

final case class ResearchFixture(state: ResearchState):
  def articles: Vector[Article] = state.articles.values.toVector.sortBy(_.slug)

object ResearchFixture:
  def at: Instant = Instant.parse("2026-12-06T10:15:30.123456Z")
  def uid: Id[Record] = Id.v7[Record](at, Id.Random(high = 9L, low = 1L))
  def origin: Id[Origin] = Id.v7[Origin](at, Id.Random(high = 9L, low = 2L))

  def article: Article = Article(
    slug = Slug("walls"),
    uid = uid,
    title = Article.Title("The walls"),
    kind = Article.Kind.Concept,
    body = Article.Body("A reading of [[alpha1990_walls]]."),
    summary = Some(Article.Summary("A brief summary")),
    tags = Vector(Article.Tag("walls, gates"), Article.Tag("stone")),
    regions = Vector(Article.Region("north, east"), Article.Region("west")),
    period = Some(Period.from(Year(-1200), Year(-1100)).getOrElse(fail("period"))),
    filter = Some(
      Article.Filter(
        query = Some(Article.Filter.Query("walls")),
        topics = Vector(Article.Filter.Topic("architecture")),
        tags = Vector(Article.Tag("stone, brick")),
        status = Vector(Article.Filter.Status("current")),
        places = Vector(Article.Filter.Place("Q123")),
        authors = Vector(Article.Filter.Author("Writer, A")),
        from = Some(Year(-1200)),
        to = Some(Year(-1100)),
        extraQueries = Vector(Article.Filter.Query("gates"))
      )
    ),
    reasons =
      Map(Article.Target("beta2000_gates") -> Article.Rationale("Outside the period, see [[alpha1990_walls]].")),
    creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)),
    origin = origin,
    created = None,
    updated = Article.Time.of(Clock.fixed(at, ZoneOffset.UTC))
  )

  def other: Article = article
    .modify(_.slug)
    .setTo(Slug("index"))
    .modify(_.title)
    .setTo(Article.Title("An index"))
    .modify(_.uid)
    .setTo(Id.v7[Record](at, Id.Random(high = 9L, low = 3L)))
    .modify(_.kind)
    .setTo(Article.Kind.Index)
    .modify(_.period)
    .setTo(None)
    .modify(_.filter)
    .setTo(None)
    .modify(_.reasons)
    .setTo(Map.empty)

  def kept: ResearchFixture = ResearchFixture(
    ResearchState(
      articles = Map(article.slug -> article, other.slug -> other),
      aliases = Map(Slug("former-walls") -> article.slug),
      links = Set(
        Article.Link(article.slug, Article.Link.Kind.Source, Article.Target("alpha1990_walls")),
        Article.Link(other.slug, Article.Link.Kind.Source, Article.Target("alpha1990_walls")),
        Article.Link(other.slug, Article.Link.Kind.Source, Article.Target("dangling2000_source")),
        Article.Link(other.slug, Article.Link.Kind.Article, Article.Target("walls")),
        Article.Link(article.slug, Article.Link.Kind.Article, Article.Target("walls"))
      )
    )
  )
