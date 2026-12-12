package com.histmersion
package domain.research.articles

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.research.articles.review.{LedgerService, PostgresLedgerRepository}
import kernel.boundary.db.NewtypeDb.given
import util.database.Database
import util.database.Sql.rows
import util.identity.Record

import com.augustnagro.magnum.sql

final class PostgresRenamingServiceSuite extends RenamingServiceContract:
  protected def withServices[A](research: ResearchState)(use: RenamingServiceContract.Services => A): A =
    ResearchFixture.database("research_r9_renaming") { database =>
      val inserted = database.transactor.write(
        ResearchFixture.catalogued(CoverageWorld.sources).flatMap(_ => ResearchFixture(research).insert)
      )
      val _ = inserted.getOrElse(fail("fixture insert"))
      val articles = ArticleService(database.transactor, PostgresArticleRepository())
      use(
        RenamingServiceContract.Services(
          articles = articles,
          site = WritingServiceContract.over(articles),
          tombstoned = tombstoned(database, _),
          writing = site => WritingService(site),
          ledgers = LedgerService(database.transactor, PostgresLedgerRepository())
        )
      )
    }

  private def tombstoned(database: Database, uids: Set[Id[Record]]): Either[Problems, Set[Id[Record]]] =
    val asked = uids.foldLeft(sql"FALSE")((found, uid) => sql"($found OR uid = $uid)")
    database.transactor
      .read(sql"SELECT uid FROM tombstones WHERE $asked ORDER BY uid".query[Id[Record]].rows)
      .map(_.toSet)
