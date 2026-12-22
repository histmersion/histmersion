package com.histmersion
package server

import domain.automation.models.{PlanPoolService, PostgresPlanPoolRepository}
import util.database.{Instance, SharedTransactor, TestDatabase}

final class PostgresQuotaPublicationSuite extends QuotaPublicationContract:
  protected def withStorage[A](
      use: (RunStorage, PlanPoolService, SharedTransactor, LeaseServiceContract.Moving) => A
  ): A =
    TestDatabase.scratch("quota_publication") { settings =>
      TestDatabase.opened(settings, Instance.Holder("quota-publication")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val clock = LeaseServiceContract.moving
        use(
          RunStorage.postgres(
            database.transactor,
            clock,
            RunServiceContract.ids(clock),
            documents = RunServiceContract.documents
          ),
          PlanPoolService(database.transactor, PostgresPlanPoolRepository()),
          database.transactor,
          clock
        )
      }
    }
