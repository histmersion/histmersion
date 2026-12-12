package com.histmersion
package domain.research.articles

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Database
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.Record

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*

final class PostgresRenamingServiceSuite extends RenamingServiceContract:
  import CoverageWorld.walls
  import WritingServiceContract.{manual, untouched}

  protected def withServices[A](research: ResearchState)(use: RenamingServiceContract.Services => A): A =
    opened(research)((_, services) => use(services))

  private def opened[A](research: ResearchState)(use: (Database, RenamingServiceContract.Services) => A): A =
    ResearchFixture.database("research_r9_renaming") { database =>
      val inserted = database.transactor.write(
        ResearchFixture.catalogued(CoverageWorld.sources).flatMap(_ => ResearchFixture(research).insert)
      )
      val _ = inserted.getOrElse(fail("fixture insert"))
      val articles = ArticleService(database.transactor, PostgresArticleRepository())
      use(
        database,
        RenamingServiceContract.Services(
          articles = articles,
          site = WritingServiceContract.over(articles),
          tombstoned = tombstoned(database, _),
          writing = site => WritingService(site)
        )
      )
    }

  private def tombstoned(database: Database, uids: Set[Id[Record]]): Either[Problems, Set[Id[Record]]] =
    val asked = uids.foldLeft(sql"FALSE")((found, uid) => sql"($found OR uid = $uid)")
    database.transactor
      .read(sql"SELECT uid FROM tombstones WHERE $asked ORDER BY uid".query[Id[Record]].rows)
      .map(_.toSet)

  private def ledgers(database: Database): Vector[Slug] =
    database.transactor
      .read(sql"""SELECT slug FROM review_ledgers ORDER BY slug COLLATE "C"""".query[Slug].rows)
      .getOrElse(fail("ledgers"))

  test("the review ledger follows a rename and goes with a delete"):
    opened(RenamingServiceContract.stored) { (database, services) =>
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      val empty = "{}"
      val creator = StoredCreator.written(manual)
      val ledger = database.transactor.write(
        Right(sql"""INSERT INTO review_ledgers (slug, ledger, creator)
                    VALUES (${walls.slug}, $empty::jsonb, $creator::jsonb)""".update.written)
      )
      assertEquals(ledger, Right(1))
      val writing = services.writing(services.site)
      val retitled = untouched.modify(_.title).setTo(Some(Article.Title("Walls")))
      assert(writing.patch(walls.slug, retitled, WritingService.Gate.Lenient, manual).isRight)
      assert(writing.rename(slug = walls.slug, to = Slug("zr_city_walls"), manual).isRight)
      assertEquals(ledgers(database), Vector(Slug("zr_city_walls")))
      assertEquals(writing.delete(walls.slug), Right(Slug("zr_city_walls")))
      assertEquals(ledgers(database), Vector.empty)
    }
