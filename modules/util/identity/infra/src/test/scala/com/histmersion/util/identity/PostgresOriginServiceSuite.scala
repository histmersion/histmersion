package com.histmersion.util.identity

import com.augustnagro.magnum.sql
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.{Instance, TestDatabase}

final class PostgresOriginServiceSuite extends OriginServiceContract:
  protected def withService[A](origin: Option[Origin])(use: OriginService => A): A =
    TestDatabase.scratch("origins") { settings =>
      TestDatabase.opened(settings, Instance.Holder("origin-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val recorded = database.transactor.write(Right(origin match
          case Some(here) =>
            sql"UPDATE instance SET id = ${here.id}, label = ${here.label}, created_at = ${here.created}".update.written
          case None => sql"DELETE FROM instance".update.written))
        assertEquals(recorded, Right(1))
        use(OriginService(transactor = database.transactor, repository = PostgresOriginRepository()))
      }
    }
