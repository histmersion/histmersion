package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried}
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, ZoneOffset}

abstract class ArticleExchangeContract extends FunSuite:
  protected def withExchanges[A](use: (ArticleExchange, ArticleExchange) => A): A

  private def exchanges[A](
      use: (ArticleExchange, ArticleExchange) => (Granted.ResearchWrite, Granted.SettingsWrite) ?=> A
  ): A =
    withExchanges((lib, home) =>
      use(lib, home)(using Granted.ResearchWrite(Principal.Local), Granted.SettingsWrite(Principal.Local))
    )

  private def creator: Creator = Creator.Unattributed(Creator.Surface.Rest)

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def time(seconds: Long): Article.Time =
    Article.Time.of(Clock.fixed(ResearchFixture.at.plusSeconds(seconds), ZoneOffset.UTC))

  private def walls: Article = ResearchFixture.article

  private def index: Article = ResearchFixture.other.modify(_.updated).setTo(time(2L))

  private def version: ArticleExchange.Version =
    val saved = Article.Version(
      slug = walls.slug,
      body = Article.Body("An earlier reading."),
      summary = None,
      updated = time(-60L),
      creator = walls.creator,
      replaced = time(1L)
    )
    ArticleExchange.Version(
      Carried.Mark(
        Id.v7[Record](ResearchFixture.at, Id.Random(high = 9L, low = 4L)),
        ResearchFixture.origin,
        Bundle.Time.lift.carried(saved.replaced),
        saved.creator
      ),
      walls.uid,
      Article.Version.Saved(Article.Version.Id(1L), saved)
    )

  private def alias: ArticleExchange.Alias = ArticleExchange.Alias(Slug("old-walls"), walls.uid, time(1L))

  private def cutoff: Bundle.Time = Bundle.Time.lift.carried(time(0L))

  private def written(exchange: ArticleExchange)(using Granted.ResearchWrite): Unit =
    val _ = accepted(exchange.stored(walls, None))
    val _ = accepted(exchange.stored(index, None))
    val _ = accepted(exchange.retained(version))
    accepted(exchange.aliased(alias))

  private def imports(snapshot: ArticleExchange.Snapshot): Vector[ArticleExchange.Import] =
    snapshot.articles.map(article => ArticleExchange.Import.Stored(article, None)) ++
      snapshot.versions.map(ArticleExchange.Import.Retained(_)) ++
      snapshot.aliases.map(ArticleExchange.Import.Aliased(_))

  private def imported(into: ArticleExchange, changes: Vector[ArticleExchange.Import])(using
      Granted.SettingsWrite
  ): Unit =
    changes.foreach(change => accepted(into.imported(change, creator)))

  test("a snapshot imported into an empty collection reads back the same articles, versions and aliases"):
    exchanges { (lib, home) =>
      written(lib)
      val whole = accepted(lib.snapshot)
      assertEquals(whole.articles.map(_.slug).toSet, Set(walls.slug, index.slug))
      assertEquals(whole.versions.map(_.mark.uid), Vector(version.mark.uid))
      assertEquals(whole.aliases, Vector(alias))
      imported(home, imports(whole))
      assertEquals(accepted(home.snapshot), whole)
    }

  test("changed(since) is the snapshot filtered by time; the first bundle and the part since equal the whole"):
    exchanges { (lib, home) =>
      val _ = accepted(lib.stored(walls, None))
      val first = accepted(lib.snapshot)
      val _ = accepted(lib.stored(index, None))
      val _ = accepted(lib.retained(version))
      val _ = accepted(lib.aliased(alias))
      val whole = accepted(lib.snapshot)
      assertEquals(accepted(lib.changed(None)), whole)
      val part = accepted(lib.changed(Some(cutoff)))
      assertEquals(part, ArticleExchange.Snapshot.changed(whole, Some(cutoff)))
      assertEquals(part.articles.map(_.slug), Vector(index.slug))
      assertEquals(part.versions.map(_.mark.uid), Vector(version.mark.uid))
      assertEquals(part.aliases, Vector(alias))
      imported(home, imports(first))
      imported(home, imports(part))
      assertEquals(accepted(home.snapshot), whole)
    }

  test("a removed version leaves its article; a removed article takes its versions and aliases with it"):
    exchanges { (lib, _) =>
      written(lib)
      val _ = accepted(lib.imported(ArticleExchange.Import.RemovedVersion(version.mark.uid), creator))
      val kept = accepted(lib.snapshot)
      assertEquals(kept.versions, Vector.empty)
      assertEquals(kept.articles.map(_.slug).toSet, Set(walls.slug, index.slug))
      val _ = accepted(lib.retained(version))
      val _ = accepted(lib.imported(ArticleExchange.Import.RemovedArticle(walls.uid), creator))
      val gone = accepted(lib.snapshot)
      assertEquals(gone.articles.map(_.slug), Vector(index.slug))
      assertEquals(gone.versions, Vector.empty)
      assertEquals(gone.aliases, Vector.empty)
      val _ = accepted(lib.imported(ArticleExchange.Import.RemovedArticle(walls.uid), creator))
      assertEquals(accepted(lib.snapshot), gone)
    }

  test("a write against a stale time is refused and changes nothing; a rename travels by uid"):
    exchanges { (lib, home) =>
      written(lib)
      imported(home, imports(accepted(lib.snapshot)))
      val before = accepted(home.snapshot)
      val stale = walls.modify(_.title).setTo(Article.Title("A stale title")).modify(_.updated).setTo(time(5L))
      assertEquals(
        home.imported(ArticleExchange.Import.Stored(stale, Some(time(4L))), creator),
        Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      )
      assertEquals(accepted(home.snapshot), before)
      val renamed = walls.modify(_.slug).setTo(Slug("ramparts")).modify(_.updated).setTo(time(5L))
      val _ = accepted(lib.stored(renamed, Some(walls.updated)))
      val part = accepted(lib.changed(Some(Bundle.Time.lift.carried(time(4L)))))
      assertEquals(part.articles.map(_.uid), Vector(walls.uid))
      part.articles.foreach(article =>
        accepted(home.imported(ArticleExchange.Import.Stored(article, Some(walls.updated)), creator))
      )
      val after = accepted(home.snapshot)
      assertEquals(after.articles.find(_.uid == walls.uid).map(_.slug), Some(Slug("ramparts")))
      assertEquals(after.versions.map(_.saved.version.slug), Vector(Slug("ramparts")))
      assertEquals(after.aliases.map(_.alias).toSet, Set(alias.alias, walls.slug))
      assertEquals(
        after.aliases.find(_.alias == walls.slug).map(_.articleUid),
        Some(walls.uid),
        "the old slug resolves to the renamed article, so [[walls]] in a body keeps working"
      )
      assertEquals(after, accepted(lib.snapshot))
    }

  test("a bundle's record of an alias a rename made on import gives the alias its time, idempotently"):
    exchanges { (lib, home) =>
      written(lib)
      imported(home, imports(accepted(lib.snapshot)))
      val renamed = walls.modify(_.slug).setTo(Slug("ramparts")).modify(_.updated).setTo(time(5L))
      val _ = accepted(home.imported(ArticleExchange.Import.Stored(renamed, Some(walls.updated)), creator))
      val recorded = ArticleExchange.Alias(walls.slug, walls.uid, time(7L))
      val _ = accepted(home.imported(ArticleExchange.Import.Aliased(recorded), creator))
      val once = accepted(home.snapshot)
      assertEquals(once.aliases.find(_.alias == walls.slug), Some(recorded))
      val _ = accepted(home.imported(ArticleExchange.Import.Aliased(recorded), creator))
      assertEquals(accepted(home.snapshot), once)
    }
