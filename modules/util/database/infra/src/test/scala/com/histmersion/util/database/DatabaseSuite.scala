package com.histmersion
package util.database

import domain.kernel.database.Transactor
import domain.kernel.problem.{Outcome, Problems}
import kernel.Secret
import util.database.Sql.{rows, streamed, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.Duration

final class DatabaseSuite extends FunSuite:
  private val application = Instance.Holder("database-suite")

  private def refusals[A](result: Either[Problems, A]): Vector[DatabaseProblem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: DatabaseProblem => problem }

  private def withDatabase[A](use: Database => A): A =
    TestDatabase.scratch("transactions", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.transactor.write(Right(sql"CREATE TABLE probe (n integer NOT NULL)".update.written))
        use(database)
      }
    }

  private def stored(transactor: Transactor): Vector[Int] =
    transactor.read(sql"SELECT n FROM probe ORDER BY n".query[Int].rows).getOrElse(fail("probe is unreadable"))

  test("a database no one answers at is the unreachable problem naming its URL, and nothing is used"):
    val url = DatabaseSettings.Url.written("jdbc:postgresql://127.0.0.1:1/nowhere_test")
    val unreachable = DatabaseSettings(
      url = url,
      login = DatabaseSettings.Login.written("nobody"),
      password = Secret(DatabaseSettings.Password("")),
      poolSize = DatabaseSettings.PoolSize(1),
      instance = Instance.Key(Instance.Key.Space(4242), Instance.Key.Server(1)),
      lockCheck = DatabaseSettings.LockCheck(30),
      query = TestDatabase.queryRole
    )
    val opened = Database.open(unreachable, application)(_ => fail("an unreachable database was used"))
    assertEquals(refusals(opened).collect { case DatabaseProblem.Unreachable(named, _) => named }, Vector(url))
    assertEquals(opened.left.toOption.map(_.head.outcome), Some(Outcome.Unreachable))

  test("a read answers what the database computes"):
    withDatabase { database =>
      assertEquals(database.transactor.read(sql"SELECT 41 + 1".query[Int].rows), Right(Vector(42)))
    }

  test("a detached snapshot uses repeatable read without changing the pool's ordinary transaction mode"):
    withDatabase { database =>
      val inside = database.transactor.snapshot(
        sql"SELECT current_setting('transaction_isolation'), current_setting('transaction_read_only')"
          .query[(String, String)]
          .rows
      )
      assertEquals(inside, Right(Vector(("repeatable read", "on"))))
      val after = database.transactor.read(
        sql"SELECT current_setting('transaction_isolation'), current_setting('transaction_read_only')"
          .query[(String, String)]
          .rows
      )
      assertEquals(after, Right(Vector(("read committed", "on"))))
    }

  test("a write that answers Right commits"):
    withDatabase { database =>
      assertEquals(database.transactor.write(Right(sql"INSERT INTO probe VALUES (1)".update.written)), Right(1))
      assertEquals(stored(database.transactor), Vector(1))
    }

  test("a write that answers Left rolls back and answers the problems"):
    withDatabase { database =>
      val refused = database.transactor.write {
        val _ = sql"INSERT INTO probe VALUES (2)".update.written
        Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
      }
      assertEquals(refusals(refused), Vector(DatabaseProblem.Quiescing))
      assertEquals(stored(database.transactor), Vector.empty)
    }

  test("a write that throws rolls back and rethrows"):
    withDatabase { database =>
      val _ = intercept[IllegalStateException] {
        database.transactor.write {
          val _ = sql"INSERT INTO probe VALUES (3)".update.written
          throw IllegalStateException("the work failed")
        }
      }
      assertEquals(stored(database.transactor), Vector.empty)
    }

  test("a cursor lends the rows inside the read, in fetches"):
    withDatabase { database =>
      val _ = database.transactor.write(
        Right(sql"INSERT INTO probe SELECT generate_series(1, 25)".update.written)
      )
      val total = database.transactor.read(
        sql"SELECT n FROM probe ORDER BY n".query[Int].streamed(Sql.FetchSize(4))(rows => rows.sum)
      )
      assertEquals(total, Right(325))
    }

  test("a read cannot write: the read transaction is no write transaction"):
    assert(compileErrors("(t: Transactor) => t.read(sql\"DELETE FROM probe\".update.written)").nonEmpty)

  test("a read transaction is read-only in the database too"):
    withDatabase { database =>
      intercept[Exception](database.transactor.read(sql"SELECT n FROM probe FOR UPDATE".query[Int].rows))
    }

  test("while a maintenance holds the gate, writes are refused and the maintenance writes through its own"):
    withDatabase { database =>
      val during = database.quiesce(Duration.ZERO) { maintenance =>
        val refused = database.transactor.write(Right(sql"INSERT INTO probe VALUES (4)".update.written))
        val own = maintenance.write(Right(sql"INSERT INTO probe VALUES (5)".update.written))
        (refusals(refused), own)
      }
      assertEquals(during, Right((Vector(DatabaseProblem.Quiescing), Right(1))))
      assertEquals(stored(database.transactor), Vector(5))
    }

  test("a maintenance waits for no write it is called from: it is refused with the writes in flight"):
    withDatabase { database =>
      val inside = database.transactor.write(Right(refusals(database.quiesce(Duration.ZERO)(_ => ()))))
      assertEquals(inside, Right(Vector(DatabaseProblem.WritesInFlight(Writes.Outstanding.counted(1)))))
    }

  test("one server per database: a second holder is refused and named, and may hold once the first lets go"):
    TestDatabase.scratch("instance", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("first-server")) { first =>
        TestDatabase.opened(settings, Instance.Holder("second-server")) { second =>
          val whileHeld = first.holding(second.holding(()))
          val holders = whileHeld.map(refusals).getOrElse(Vector.empty).collect { case DatabaseProblem.Held(holder) =>
            holder.toString
          }
          assert(holders.exists(_.startsWith("first-server, Postgres session ")), holders.toString)
          assertEquals(second.holding("held"), Right("held"))
        }
      }
    }

  test("a holder whose session died takes the lock again on its check, or names who took it meanwhile"):
    def holders(result: Either[Problems, ?]): Vector[String] =
      refusals(result).collect { case DatabaseProblem.Held(holder) => holder.toString }
    def terminated(database: Database): Either[Problems, Vector[Int]] =
      database.transactor.read(
        sql"""SELECT count(pg_terminate_backend(a.pid, 5000))::int
                FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid
               WHERE l.locktype = 'advisory' AND l.granted AND l.classid::bigint = 4242 AND l.objid::bigint = 1
                 AND l.database = (SELECT oid FROM pg_database WHERE datname = current_database())"""
          .query[Int]
          .rows
      )
    TestDatabase.scratch("relock", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("first-server")) { first =>
        TestDatabase.opened(settings, Instance.Holder("second-server")) { second =>
          val outcome = first.holding {
            val held = summon[Database.Held]
            assertEquals(held.check(), Right(()))
            assertEquals(terminated(second), Right(Vector(1)))
            assertEquals(held.check(), Right(()))
            val refused = holders(second.holding(()))
            assert(refused.exists(_.startsWith("first-server, Postgres session ")), refused.toString)
            assertEquals(terminated(second), Right(Vector(1)))
            second.holding(holders(held.check()))
          }
          outcome match
            case Right(Right(named)) =>
              assert(named.exists(_.startsWith("second-server, Postgres session ")), named.toString)
            case other => fail(other.toString)
          assertEquals(first.holding("held again"), Right("held again"))
        }
      }
    }
