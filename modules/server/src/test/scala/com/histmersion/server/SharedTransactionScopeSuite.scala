package com.histmersion
package server

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Instance, SharedMemory, SharedState, SharedTransactor, TestDatabase}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import com.augustnagro.magnum.sql
import munit.FunSuite

import scala.caps.SharedCapability

final class SharedTransactionScopeSuite extends FunSuite:
  private trait Probe extends SharedCapability:
    def transactions: SharedTransactor
    def ordinary: Either[Problems, Int]
    def cycle(index: Int): Either[Problems, Int] =
      for
        first <- transactions.atomically(Right(index))
        second <- transactions.readOnly(Right(first))
        third <- transactions.atomically(Right(second))
        _ <- ordinary
      yield third

  final private class DatabaseProbe(transactor: Transactor & SharedTransactor) extends Probe:
    def transactions: SharedTransactor = transactor
    def ordinary: Either[Problems, Int] = transactor.write {
      sql"SELECT 1".query[Int].rows.map(_.sum)
    }

  final private class MemoryProbe(val transactions: SharedMemory, state: SharedState[Int]) extends Probe:
    def ordinary: Either[Problems, Int] = state.joined {
      Right(state.updateAndGet(_ + 1))
    }

  private def exercise(probe: Probe): Unit =
    val contexts = Vector.fill(64)(SharedMemory())
    Scope.supervisedWith(probe) {
      val workers = Vector.tabulate(8) { worker =>
        Scope.fork {
          (0 until 128).foreach { index =>
            val unrelated = contexts((index + worker) % contexts.size)
            assertEquals(unrelated.atomically(probe.cycle(index)), Right(index))
            val refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)
            assertEquals(probe.transactions.atomically[Unit](Left(refused)), Left(refused))
            assertEquals(unrelated.readOnly(probe.cycle(worker)), Right(worker))
            val _ = intercept[IllegalArgumentException] {
              probe.transactions.atomically[Unit](throw IllegalArgumentException("scope exit"))
            }
            assertEquals(probe.cycle(index), Right(index))
          }
        }
      }
      workers.foreach(_.join())
    }
    assertEquals(probe.cycle(999), Right(999))

  test("memory shared bindings end after success, refusal and exception on concurrent workers"):
    val memory = SharedMemory()
    exercise(MemoryProbe(memory, memory.cell(0)))

  test("database shared bindings end after success, refusal and exception on concurrent workers"):
    TestDatabase.scratch("shared-scope-workers") { settings =>
      TestDatabase.opened(settings, Instance.Holder("shared-scope-workers")) { database =>
        exercise(DatabaseProbe(database.transactor))
      }
    }
