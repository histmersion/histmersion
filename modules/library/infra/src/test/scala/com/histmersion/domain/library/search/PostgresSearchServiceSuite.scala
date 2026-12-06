package com.histmersion.domain.library.search

import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.findings.FindingSeed
import com.histmersion.domain.library.sources.SourceSeed
import com.histmersion.util.database.{Instance, TestDatabase}

final class PostgresSearchServiceSuite extends SearchServiceContract:
  private def application: Instance.Holder = Instance.Holder("search-service-suite")

  private def linked(placed: Vector[Search.Placed]): String =
    val rows = placed.flatMap(one => one.places.map(place => s"('${one.finding.id}', '$place')"))
    if rows.isEmpty then "SELECT 1"
    else
      s"SET session_replication_role = replica; INSERT INTO finding_places (finding_id, place_id) VALUES ${rows.mkString(", ")}"

  protected def withService[A](seeded: LibraryState, placed: Vector[Search.Placed])(use: SearchService => A): A =
    TestDatabase.scratch("search") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(Right(SourceSeed.written(seeded) + FindingSeed.written(seeded)))
          .getOrElse(fail("the seed was refused"))
        TestDatabase.scripted("search", linked(placed))
        use(SearchService(transactor = database.transactor, repository = PostgresSearchRepository(), site = site))
      }
    }
