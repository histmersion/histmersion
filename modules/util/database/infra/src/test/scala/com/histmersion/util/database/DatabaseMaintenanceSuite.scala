package com.histmersion
package util.database

import domain.kernel.problem.Problem
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.Duration

final class DatabaseMaintenanceSuite extends FunSuite:
  private def latest: Schema.Version = Schema.Version.written(Migrator.names.last.drop(1).takeWhile(_.isDigit))

  test("retained exclusive access is fenced after maintenance ends"):
    TestDatabase.scratch("m8_retired_quiet") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-retired-quiet")) { database =>
        val retained = database.quiesce(Duration.ZERO)(identity).fold(problems => fail(problems.toString), identity)
        assertEquals(retained.write(Right(1)).left.toOption.map(_.head), Some(DatabaseProblem.Fenced))
        assertEquals(intercept[Problem.Raised](retained.read(1)).problems.head, DatabaseProblem.Fenced)
        assertEquals(database.transactor.read(2), 2)
      }
    }

  test("real vacuum is autocommit, confines registration and existence, and takes the write gate"):
    TestDatabase.scratch("m8_vacuum") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-vacuum")) { database =>
        assert(database.migrate().isRight)
        val sources = Schema.Table("sources")
        val registered = Set(sources, Schema.Table("absent_table"))
        assertEquals(database.maintenance.vacuum(sources, registered, Schema.Analyze.Refresh), Right(()))
        assertEquals(
          database.maintenance.vacuum(sources, Set.empty, Schema.Analyze.Keep).left.toOption.map(_.head),
          Some(DatabaseProblem.UnregisteredMaintenanceTable(sources))
        )
        assertEquals(
          database.maintenance
            .vacuum(Schema.Table("absent_table"), registered, Schema.Analyze.Keep)
            .left
            .toOption
            .map(_.head),
          Some(DatabaseProblem.MissingMaintenanceTable(Schema.Table("absent_table")))
        )
        assertEquals(
          database.quiesce(Duration.ZERO) { _ =>
            database.maintenance.vacuum(sources, registered, Schema.Analyze.Keep).left.toOption.map(_.head)
          },
          Right(Some(DatabaseProblem.Quiescing))
        )
        assertEquals(database.maintenance.vacuum(sources, registered, Schema.Analyze.Keep), Right(()))
      }
    }

  test("maintenance fences queued workers, closes reads, renews pools and leaves the database usable"):
    TestDatabase.scratchQuery("m8_fence") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-fence")) { database =>
        assert(database.migrate().isRight)
        database.queryAccess { access =>
          database
            .holding {
              val queued = database.worker().fold(problems => fail(problems.toString), identity)
              val maintenance = database.exclusively(Duration.ZERO) {
                val quiet = summon[Database.Quiet].transactor
                val refused = intercept[Problem.Raised](database.transactor.read(1))
                assertEquals(refused.problems.head, DatabaseProblem.Quiescing)
                assertEquals(database.worker().left.toOption.map(_.head), Some(DatabaseProblem.Quiescing))
                val query =
                  Statement.single(Statement.Asked("SELECT 1")).fold(problems => fail(problems.toString), identity)
                assertEquals(access.run(query).left.toOption.map(_.head), Some(DatabaseProblem.Quiescing))
                assertEquals(access.relations().left.toOption.map(_.head), Some(DatabaseProblem.Quiescing))
                assert(quiet.write(Right(sql"CREATE TABLE renewed (n integer)".update.written)).isRight)
                database.restored(access)
              }
              assertEquals(maintenance, Right(Right(latest)))
              assertEquals(queued(1).left.toOption.map(_.head), Some(DatabaseProblem.Fenced))
              assertEquals(database.worker().flatMap(_(2)), Right(2))
              assertEquals(
                database.transactor.write(Right(sql"INSERT INTO renewed VALUES (3)".update.written)),
                Right(1)
              )
              assertEquals(
                database.transactor.read(sql"SELECT n FROM renewed ORDER BY n".query[Int].rows),
                Right(Vector(3))
              )
              val query = Statement
                .single(Statement.Asked("SELECT n FROM renewed ORDER BY n"))
                .fold(problems => fail(problems.toString), identity)
              assert(access.run(query).isRight)
              val settings = database.transactor.read(
                sql"SELECT current_setting('random_page_cost'), current_setting('plan_cache_mode')"
                  .query[(String, String)]
                  .rows
              )
              assertEquals(settings, Right(Vector(("1.1", "force_custom_plan"))))
              assert(summon[Database.Held].check().isRight)
            }
            .fold(problems => fail(problems.toString), identity)
        }
      }
    }

  test("read-only pool renewal preserves code-point table order under a linguistic collation"):
    TestDatabase.scratchQuery("m8_pool_order", TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-pool-order")) { database =>
        assert(database.migrate().isRight)
        assert(
          database.transactor
            .write(Right(sql"""CREATE TABLE "!" (b integer, a text);
          CREATE TABLE "Z" (b integer, a text); CREATE TABLE "a" (b integer, a text);
          CREATE TABLE "é" (b integer, a text); CREATE TABLE "" (b integer, a text);
          CREATE TABLE "𐐀" (b integer, a text)""".update.written))
            .isRight
        )
        database.queryAccess { access =>
          val expected = Vector("!", "Z", "a", "é", "", "𐐀").map(Schema.Table.written)
          def ordered(): Unit =
            val relations = access.relations().fold(problems => fail(problems.toString), identity)
            val selected = relations.filter(relation => expected.contains(relation.name))
            assertEquals(selected.map(_.name), expected)
            selected.foreach(relation =>
              assertEquals(relation.fields.map(_.name), Vector(Schema.Column("b"), Schema.Column("a")))
            )
          ordered()
          database
            .holding {
              assertEquals(
                database.exclusively(Duration.ZERO)(database.restored(access)),
                Right(Right(latest))
              )
            }
            .fold(problems => fail(problems.toString), identity)
          ordered()
        }
      }
    }

  test("migration failure still renews settings, query grants and the lock before reopening"):
    TestDatabase.scratchQuery("m8_failed_migration") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-failed-migration")) { database =>
        assert(database.migrate().isRight)
        database.queryAccess { access =>
          database
            .holding {
              val result = database.exclusively(Duration.ZERO) {
                val quiet = summon[Database.Quiet].transactor
                assert(
                  quiet
                    .write(
                      Right(sql"UPDATE flyway_schema_history SET checksum = 0 WHERE version = '116'".update.written)
                    )
                    .isRight
                )
                assert(quiet.write(Right(sql"CREATE TABLE recovered_after_failure (n integer)".update.written)).isRight)
                database.restored(access)
              }
              assert(result.exists(_.isLeft))
              assert(
                database.transactor
                  .write(Right(sql"INSERT INTO recovered_after_failure VALUES (7)".update.written))
                  .isRight
              )
              val query = Statement
                .single(Statement.Asked("SELECT n FROM recovered_after_failure ORDER BY n"))
                .fold(problems => fail(problems.toString), identity)
              assert(access.run(query).isRight)
              assert(summon[Database.Held].check().isRight)
            }
            .fold(problems => fail(problems.toString), identity)
        }
      }
    }
