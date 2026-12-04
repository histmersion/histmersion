package com.histmersion.domain.personal

import com.histmersion.util.database.{Database, Instance, TestDatabase}
import java.time.Clock

final class PostgresSeenServiceSuite extends SeenServiceContract:
  private def application: Instance.Holder = Instance.Holder("seen-service-suite")

  protected def withService[A](clock: Clock)(use: SeenService => A): A =
    TestDatabase.scratch("seen") { settings =>
      Database.open(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(SeenService(transactor = database.transactor, repository = PostgresSeenRepository(), clock = clock))
      }
    }
