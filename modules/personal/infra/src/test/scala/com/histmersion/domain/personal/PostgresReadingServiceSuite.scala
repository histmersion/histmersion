package com.histmersion.domain.personal

import com.histmersion.util.database.{Database, Instance, TestDatabase}

final class PostgresReadingServiceSuite extends ReadingServiceContract:
  private def application: Instance.Holder = Instance.Holder("reading-service-suite")

  protected def withService[A](site: ReadingService.Site)(use: ReadingService => A): A =
    TestDatabase.scratch("reading") { settings =>
      Database.open(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(ReadingService(transactor = database.transactor, repository = PostgresReadMarkRepository(), site = site))
      }
    }
