package com.histmersion.server.logging

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.entity.IdSource
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.log.{Event, LogService, PostgresEventRepository}
import com.histmersion.util.log.stored.StoredChange
import java.time.Clock

final class PostgresLogServiceSuite extends LogServiceContract:
  protected def withService[A](clock: Clock, ids: IdSource, journal: Event.Journal)(
      use: (LogService, LogServiceContract.Triggers) => A
  ): A =
    TestDatabase.scratch("logservice") { settings =>
      TestDatabase.opened(settings, Instance.Holder("log-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val transactor = database.transactor
        val cleared = transactor.write(
          Right(sql"DELETE FROM log_writes".update.written + sql"DELETE FROM log_counts".update.written)
        )
        assert(cleared.isRight, "the migrations' own staged writes are cleared")
        use(
          LogService(transactor, PostgresEventRepository(), journal, clock, ids),
          PostgresLogServiceSuite.Triggers(transactor)
        )
      }
    }

object PostgresLogServiceSuite:
  final class Triggers(transactor: Transactor) extends LogServiceContract.Triggers:
    def staged(log: LogService, write: LogServiceContract.Staged): Unit =
      val op = StoredChange.of(write.change).op
      val inserted = transactor.write(
        Right(
          sql"""INSERT INTO log_writes (id, at, trace, label, tbl, op, rows, keys, citekeys)
                VALUES (${write.id}, ${write.at}, ${write.trace.id}, ${write.trace.label}, ${write.table}, $op,
                        ${write.rows}, ${write.keys}::text[], ${write.citekeys}::text[])""".update.written
        )
      )
      assert(inserted == Right(1), inserted.toString)

    def tallied(log: LogService, tally: Event.Tally): Unit =
      val op = StoredChange.of(tally.change).op
      val inserted = transactor.write(
        Right(
          sql"""INSERT INTO log_counts (minute, tbl, op, n)
                VALUES (${tally.minute}, ${tally.table}, $op, ${tally.count})""".update.written
        )
      )
      assert(inserted == Right(1), inserted.toString)
