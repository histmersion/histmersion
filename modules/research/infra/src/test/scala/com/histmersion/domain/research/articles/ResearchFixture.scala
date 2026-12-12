package com.histmersion.domain.research.articles

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.WriteTx
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import com.histmersion.domain.research.stored.{ArticleRow, CoverageStored, LedgerStored}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.PeriodDb
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.{Database, Instance, TestDatabase}
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.identity.{Origin, Record}
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import munit.Assertions.fail

final case class ResearchFixture(state: ResearchState):
  def articles: Vector[Article] = state.articles.values.toVector.sortBy(_.slug)

  def insert(using WriteTx): Either[Problems, Unit] =
    articles.foreach { article =>
      val filter = article.filter.map(CoverageStored.written)
      val reasons = CoverageStored.written(article.reasons)
      val period = article.period.map(PeriodDb.text)
      val creator = StoredCreator.written(article.creator)
      val _ = sql"""INSERT INTO articles (slug, uid, title, kind, body, summary, tags, regions, period,
                        coverage_filter, coverage_reasons, creator, origin, created_at, updated_at)
                    VALUES (${article.slug}, ${article.uid}, ${article.title}, ${ArticleRow.word(article.kind)},
                        ${article.body}, ${article.summary}, ${article.tags}, ${article.regions}, $period::int8range,
                        $filter::jsonb, $reasons::jsonb, $creator::jsonb, ${article.origin}, ${article.created}, ${article.updated})""".update.written
    }
    state.aliases.foreach { (former, current) =>
      val _ = sql"INSERT INTO article_aliases (alias, slug) VALUES ($former, $current)".update.written
    }
    state.links.foreach { link =>
      val kind = link.kind match
        case Article.Link.Kind.Article => "article"
        case Article.Link.Kind.Source  => "source"
      val _ =
        sql"INSERT INTO article_links (src_slug, target_kind, target) VALUES (${link.from}, $kind, ${link.target})".update.written
    }
    state.ledgers.toVector.sortBy((slug, _) => slug).foreach { (slug, ledger) =>
      val document = LedgerStored.written(ledger)
      val creator = StoredCreator.written(Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)))
      val _ = sql"""INSERT INTO review_ledgers (slug, ledger, creator)
                    VALUES ($slug, $document::jsonb, $creator::jsonb)""".update.written
    }
    if state.critiques.nonEmpty then
      val _ = sql"SET LOCAL session_replication_role = replica".update.written
    state.critiques.foreach { reason =>
      val _ = sql"""INSERT INTO article_critique_reasons (slug, src, dst, reason, set_by)
                    VALUES (${reason.slug}, ${reason.src}, ${reason.dst}, ${reason.text}, ${reason.by})""".update.written
    }
    Right(())

object ResearchFixture:
  def catalogued(sources: Vector[Source])(using WriteTx): Either[Problems, Unit] =
    sources.foreach { source =>
      val _ = sql"""INSERT INTO sources (citekey, title, creator)
                    VALUES (${source.citekey}, ${source.title}, '{"kind": "unattributed", "surface": "rest"}'::jsonb)""".update.written
    }
    Right(())

  def database[A](suite: String)(use: Database => A): A =
    TestDatabase.scratch(suite, collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("research-r1")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(database)
      }
    }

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
      ),
      critiques = Vector(walled, gated, indexed),
      versions = Vector.empty,
      issued = None
    )
  )

  private def titledAs(slug: Slug, title: Article.Title, low: Long): Article =
    other
      .modify(_.slug)
      .setTo(slug)
      .modify(_.title)
      .setTo(title)
      .modify(_.uid)
      .setTo(Id.v7[Record](at, Id.Random(high = 10L, low = low)))

  def titles: Vector[Article] = Vector(
    titledAs(Slug("t-emoji"), Article.Title("😀 a face"), 1L),
    titledAs(Slug("t-wide"), Article.Title("！ a wide mark"), 2L),
    titledAs(Slug("t-accent"), Article.Title("Éclair"), 3L),
    titledAs(Slug("t-plain"), Article.Title("eclair"), 4L),
    titledAs(Slug("t-lower"), Article.Title("apple"), 5L),
    titledAs(Slug("t-upper"), Article.Title("Apple"), 6L),
    titledAs(Slug("t-dash"), Article.Title("a-b"), 7L),
    titledAs(Slug("t-tie2"), Article.Title("ab"), 8L),
    titledAs(Slug("t-tie1"), Article.Title("ab"), 9L)
  )

  def titled: ResearchFixture = ResearchFixture(
    ResearchState(
      articles = titles.map(article => article.slug -> article).toMap,
      aliases = Map.empty,
      links = titles
        .map(article => Article.Link(article.slug, Article.Link.Kind.Source, Article.Target("alpha1990_walls")))
        .toSet,
      critiques = Vector.empty,
      versions = Vector.empty,
      issued = None
    )
  )

  def walled: Critique.Reason = Critique.Reason(
    slug = article.slug,
    src = Citekey("gamma1975_kings"),
    dst = Citekey("alpha1990_walls"),
    text = Article.Rationale("About trade, not the walls; see [[alpha1990_walls]]."),
    by = Critique.Setter("person")
  )

  def gated: Critique.Reason = Critique.Reason(
    slug = article.slug,
    src = Citekey("beta2000_gates"),
    dst = Citekey("alpha1990_walls"),
    text = Article.Rationale("Gates, not walls"),
    by = Critique.Setter("agent")
  )

  def indexed: Critique.Reason = Critique.Reason(
    slug = other.slug,
    src = Citekey("beta2000_gates"),
    dst = Citekey("alpha1990_walls"),
    text = Article.Rationale("Listed only"),
    by = Critique.Setter("person")
  )
