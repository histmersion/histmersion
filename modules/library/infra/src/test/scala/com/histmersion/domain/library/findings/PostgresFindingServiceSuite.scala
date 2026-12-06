package com.histmersion.domain.library.findings

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.{PostgresSourceRepository, Samples, SourceSeed, SourceService}
import com.histmersion.util.database.{DatabaseProblem, Instance, Schema, TestDatabase}
import com.histmersion.util.database.Sql.written

final class PostgresFindingServiceSuite extends FindingServiceContract:
  private def application: Instance.Holder = Instance.Holder("finding-service-suite")

  private def opened[A](name: String, seeded: LibraryState)(use: (FindingService, Transactor) => A): A =
    TestDatabase.scratch(name) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(Right(SourceSeed.written(seeded) + FindingSeed.written(seeded)))
          .getOrElse(fail("the seed was refused"))
        val sources =
          SourceService(transactor = database.transactor, repository = PostgresSourceRepository(), site = Samples.site)
        use(
          FindingService(transactor = database.transactor, repository = PostgresFindingRepository(), sources = sources),
          database.transactor
        )
      }
    }

  protected def withService[A](seeded: LibraryState)(use: FindingService => A): A =
    opened("findings", seeded)((service, _) => use(service))

  test("a stored word the model does not know is the column's problem, never a default"):
    opened("findingword", library) { (findings, transactor) =>
      val changed = transactor.write(
        Right(sql"UPDATE findings SET confidence = 'certain' WHERE id = 'zqbeta2001_cove#1'".update.written)
      )
      assertEquals(changed, Right(1))
      assertEquals(
        findings.ofSource(Samples.cove.citekey).left.map(_.toVector),
        Left(Vector(DatabaseProblem.Unreadable(table = Schema.Table("findings"), column = Schema.Column("confidence"))))
      )
    }
