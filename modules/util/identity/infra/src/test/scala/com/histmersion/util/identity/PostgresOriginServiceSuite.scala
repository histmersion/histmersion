package com.histmersion
package util.identity

import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, SharedTransactor, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

final class PostgresOriginServiceSuite extends OriginServiceContract:
  protected def withScope[A](origin: Option[Origin])(use: (OriginService, SharedTransactor) => A): A =
    TestDatabase.scratch("origins") { settings =>
      TestDatabase.opened(settings, Instance.Holder("origin-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val recorded = database.transactor.write(Right(origin match
          case Some(here) =>
            sql"UPDATE instance SET id = ${here.id}, label = ${here.label}, created_at = ${here.created}".update.written
          case None => sql"DELETE FROM instance".update.written))
        assertEquals(recorded, Right(1))
        use(
          OriginService(transactor = database.transactor, repository = PostgresOriginRepository()),
          database.transactor
        )
      }
    }
