package com.histmersion.util.identity

import com.augustnagro.magnum.sql
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.{Instance, TestDatabase}

final class PostgresRecordServiceSuite extends RecordServiceContract:
  protected def withService[A](kept: RecordServiceContract.Kept)(use: RecordService => A): A =
    TestDatabase.scratch("records") { settings =>
      TestDatabase.opened(settings, Instance.Holder("record-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val recorded = database.transactor.write(
          Right(
            kept.redirects
              .map((retired, current) =>
                sql"INSERT INTO uid_aliases (alias_uid, uid, kind) VALUES ($retired, $current, 'source')".update.written
              )
              .sum +
              kept.tombstones
                .map((uid, at) => sql"""INSERT INTO tombstones (uid, kind, origin, deleted_at)
                      SELECT $uid, 'source', id, $at FROM instance""".update.written)
                .sum
          )
        )
        assertEquals(recorded, Right(kept.redirects.size + kept.tombstones.size))
        use(RecordService(transactor = database.transactor, repository = PostgresRecordRepository()))
      }
    }
