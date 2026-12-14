package com.histmersion
package util.data.maintenance

import util.database.{DatabaseProblem, Instance, TestDatabase, Writes}
import util.database.Sql.{rows, written}
import util.runtime.Scope

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.Duration
import java.util.concurrent.{CountDownLatch, TimeUnit}

final class MaintenanceLifecycleSuite extends FunSuite:
  private def awaited(latch: CountDownLatch): Unit = assert(latch.await(5L, TimeUnit.SECONDS))

  test("active worker leases drain and queued workers cannot enter the restored epoch"):
    TestDatabase.scratch("m8_worker_drain") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-worker-drain")) { database =>
        assert(database.migrate().isRight)
        assert(database.transactor.write(Right(sql"CREATE TABLE drained_worker (n integer)".update.written)).isRight)
        val active = database.worker().fold(problems => fail(problems.toString), identity)
        val queued = database.worker().fold(problems => fail(problems.toString), identity)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        Scope.supervised {
          val worker = Scope.fork(active {
            entered.countDown()
            val released = release.await(20L, TimeUnit.SECONDS)
            (released, database.transactor.write(Right(sql"INSERT INTO drained_worker VALUES (7)".update.written)))
          })
          try
            awaited(entered)
            val maintenance = Scope.fork(database.exclusively(Duration.ofSeconds(5L))(2))
            var closed = false
            val deadline = System.nanoTime() + Duration.ofSeconds(5L).toNanos
            while !closed && System.nanoTime() < deadline do
              closed = database.worker().isLeft
              if !closed then Scope.sleep(Duration.ofMillis(1L))
            assert(closed, "the maintenance fork did not close admission")
            assertEquals(database.transactor.read(3), 3)
            val waiting = Scope.fork(queued(fail("a stale queued worker entered the database")))
            release.countDown()
            assertEquals(worker.join(), Right((true, Right(1))))
            assertEquals(maintenance.join(), Right(2))
            assertEquals(waiting.join().left.toOption.map(_.head), Some(DatabaseProblem.Fenced))
            assertEquals(database.transactor.read(4), 4)
            assertEquals(database.worker().flatMap(_(5)), Right(5))
            assertEquals(
              database.transactor.read(sql"SELECT n FROM drained_worker ORDER BY n".query[Int].rows),
              Right(Vector(7))
            )
          finally release.countDown()
        }
      }
    }

  test("a connection that cannot drain preserves the epoch and reopens usable access"):
    TestDatabase.scratch("m8_connection_drain") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-connection-drain")) { database =>
        val queued = database.worker().fold(problems => fail(problems.toString), identity)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        Scope.supervised {
          val reader = Scope.fork(database.transactor.read {
            entered.countDown()
            release.await(20L, TimeUnit.SECONDS)
          })
          try
            awaited(entered)
            assertEquals(
              database
                .exclusively(Duration.ZERO)(fail("an active connection was not drained"))
                .left
                .toOption
                .map(_.head),
              Some(DatabaseProblem.WritesInFlight(Writes.Outstanding(1)))
            )
            release.countDown()
            assertEquals(reader.join(), true)
            assertEquals(queued(7), Right(7))
            assertEquals(database.transactor.read(8), 8)
          finally release.countDown()
        }
      }
    }
