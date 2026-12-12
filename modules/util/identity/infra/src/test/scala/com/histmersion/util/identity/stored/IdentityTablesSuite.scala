package com.histmersion.util.identity.stored

import com.augustnagro.magnum.sql
import com.histmersion.util.database.{Instance, Sql, TestDatabase}
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.identity.{Alias, Origin, Record, Tombstone}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class IdentityTablesSuite extends FunSuite:
  private val origin = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L))
  private val retired = Id.v7[Record](Instant.parse("2026-12-04T10:00:01Z"), Id.Random(high = 3L, low = 4L))
  private val current = Id.v7[Record](Instant.parse("2026-12-04T10:00:02Z"), Id.Random(high = 5L, low = 6L))
  private val at = Record.Time.of(Clock.fixed(Instant.parse("2026-12-04T10:15:30Z"), ZoneOffset.UTC))

  test("every row of the identity tables reads through its row type into the model"):
    TestDatabase.scratch("identitytables") { settings =>
      TestDatabase.opened(settings, Instance.Holder("identity-tables-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write(
          Right(
            Vector(
              sql"UPDATE instance SET id = $origin, label = 'here', created_at = $at".update.written,
              sql"""INSERT INTO uid_aliases (alias_uid, uid, kind, created_at)
                    VALUES ($retired, $current, 'source', $at)""".update.written,
              sql"INSERT INTO tombstones (uid, kind, origin, deleted_at) VALUES ($retired, 'event', $origin, $at)".update.written,
              sql"""INSERT INTO alias_tombstones (alias, source_uid, deleted_at)
                    VALUES ('hittite2003', $current, $at)""".update.written
            ).sum
          )
        )
        assertEquals(seeded, Right(4))
        val report = database.transactor.read(IdentityTables().check(Sql.FetchSize(2)))
        assertEquals(
          report,
          Right(IdentityTables.Report(origins = 1L, aliases = 1L, tombstones = 1L, removedAliases = 1L))
        )
        val read = database.transactor.read(
          (
            sql"${OriginRow.selected}".query[OriginRow].rows.map(_.map(_.origin)),
            sql"${AliasRow.selected}".query[AliasRow].rows.map(_.map(_.alias)),
            sql"${TombstoneRow.selected}".query[TombstoneRow].rows.map(_.map(_.tombstone)),
            sql"${RemovedAliasRow.selected}".query[RemovedAliasRow].rows.map(_.map(_.removed))
          )
        )
        assertEquals(
          read,
          (
            Right(Vector(Origin(origin, Some(Origin.Label("here")), at))),
            Right(Vector(Alias(retired = retired, current = current, Record.Kind("source"), None, at))),
            Right(Vector(Tombstone(retired, Record.Kind("event"), origin, at))),
            Right(Vector(Alias.Removed(Alias.Name("hittite2003"), current, origin, at)))
          )
        )
      }
    }
