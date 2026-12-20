package com.histmersion
package util.database

import util.database.Sql.rows

import com.augustnagro.magnum.sql
import munit.FunSuite
import org.flywaydb.core.Flyway

final class MigratorSuite extends FunSuite:
  private val application = Instance.Holder("migrator-suite")
  private def versions: Vector[String] = Migrator.names.map(_.drop(1).takeWhile(_.isDigit)).toVector
  private def latest: Schema.Version = Schema.Version.written(versions.last)

  private def applied(database: Database): Vector[String] =
    database.transactor
      .read(
        sql"SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank".query[String].rows
      )
      .getOrElse(fail("the history is unreadable"))

  test("the index lists the adopted chain V109-V116 in order"):
    assertEquals(
      Migrator.names.take(7),
      List(
        "V109__schema.sql",
        "V110__problems_as_entries.sql",
        "V111__structured_log.sql",
        "V112__acquire_attempts.sql",
        "V113__queue_creator_actor.sql",
        "V115__record_creators.sql",
        "V116__record_creators_required.sql"
      )
    )

  test("an empty database applies every indexed migration, and a second start applies nothing"):
    TestDatabase.scratch("migrate", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, application) { database =>
        assertEquals(database.migrate(), Right(latest))
        val first = applied(database)
        assertEquals(first, versions)
        assertEquals(database.migrate(), Right(latest))
        assertEquals(applied(database), first)
        assertEquals(database.transactor.read(sql"SELECT count(*) FROM jobs".query[Long].rows), Right(Vector(0L)))
      }
    }

  test("the query role is ensured before the chain, as often as asked"):
    TestDatabase.scratch("role", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, application) { database =>
        Migrator.ensureQueryRole(database.dataSource)
        Migrator.ensureQueryRole(database.dataSource)
        assertEquals(
          database.transactor.read(
            sql"SELECT rolcanlogin, rolsuper FROM pg_roles WHERE rolname = 'histmersion_query'"
              .query[(Boolean, Boolean)]
              .rows
          ),
          Right(Vector((true, false)))
        )
        assertEquals(
          database.transactor.read(
            sql"""SELECT count(*) FROM pg_db_role_setting s JOIN pg_roles r ON r.oid = s.setrole
                  WHERE r.rolname = 'histmersion_query' AND s.setdatabase = 0
                    AND 'default_transaction_read_only=on' = ANY (s.setconfig)
                    AND 'search_path=public' = ANY (s.setconfig)""".query[Long].rows
          ),
          Right(Vector(1L))
        )
        assertEquals(database.migrate(), Right(latest))
      }
    }

  test("a database whose history stops below V116 is refused, not migrated"):
    TestDatabase.scratch("behind", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = Flyway
          .configure()
          .configuration(Migrator.configured(database.dataSource).getConfiguration)
          .target("113")
          .load()
          .migrate()
        val refusals = database.migrate().left.toOption.map(_.toVector).getOrElse(Vector.empty).collect {
          case problem: DatabaseProblem => problem
        }
        assertEquals(
          refusals,
          Vector(DatabaseProblem.SchemaBehind(found = Schema.Version("113"), required = Schema.Version("116")))
        )
        assertEquals(applied(database).last, "113")
      }
    }
