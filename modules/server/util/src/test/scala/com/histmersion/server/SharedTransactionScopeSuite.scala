package com.histmersion
package server

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Instance, SharedMemory, SharedState, SharedTransactor, TestDatabase}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.util.concurrent.Exchanger

import scala.caps.SharedCapability

final class SharedTransactionScopeSuite extends FunSuite:
  private trait Probe extends SharedCapability:
    def transactions: SharedTransactor
    def ordinary: Either[Problems, Int]
    def record: Either[Problems, Int] = ordinary
    def recorded: Either[Problems, Int]
    def unlocked: Either[Problems, Int] = ordinary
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
    def prepared: Either[Problems, Int] = transactor.write {
      Right(sql"CREATE TABLE fork_probe (n int NOT NULL)".update.written)
    }
    override def record: Either[Problems, Int] = transactor.write {
      Right(sql"INSERT INTO fork_probe (n) VALUES (1)".update.written)
    }
    def recorded: Either[Problems, Int] = transactor.read {
      sql"SELECT count(*)::int FROM fork_probe".query[Int].rows.map(_.sum)
    }

  final private class MemoryProbe(val transactions: SharedMemory, state: SharedState[Int]) extends Probe:
    def ordinary: Either[Problems, Int] = state.joined {
      Right(state.updateAndGet(_ + 1))
    }
    override def unlocked: Either[Problems, Int] = state.joined(Right(0))
    def recorded: Either[Problems, Int] = Right(state.get())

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

  private def interleaved(probe: Probe, pairs: Int, rounds: Int): Unit =
    val handoffs = Vector.fill(pairs)(Exchanger[Int]())
    Scope.supervisedWith(probe) {
      val openers = handoffs.map { handoff =>
        Scope.fork {
          (0 until rounds).foreach { round =>
            val inside = probe.transactions.atomically {
              val _ = handoff.exchange(round)
              probe.ordinary.map(_ => round)
            }
            assertEquals(inside, Right(round))
          }
        }
      }
      val outsiders = handoffs.map { handoff =>
        Scope.fork {
          (0 until rounds).foreach { round =>
            assertEquals(handoff.exchange(round), round)
            assert(probe.unlocked.isRight)
          }
        }
      }
      (openers ++ outsiders).foreach(_.join())
    }

  private def forkInside(probe: Probe): Unit =
    Scope.supervisedWith(probe) {
      val refused = intercept[IllegalStateException] {
        probe.transactions.atomically {
          val _ = probe.record
          Scope.fork(probe.record).join()
        }
      }
      assertEquals(refused.getMessage, "a fork cannot run inside a shared transaction")
      assertEquals(probe.recorded, Right(0))
      val _ = intercept[IllegalStateException] {
        probe.transactions.readOnly(Scope.fork(probe.recorded).join())
      }
      assertEquals(Scope.fork(probe.record).join(), Right(1))
      assertEquals(probe.recorded, Right(1))
    }

  test("a fork inside a memory shared transaction is refused and rolls the scope back; one outside writes"):
    val memory = SharedMemory()
    forkInside(MemoryProbe(memory, memory.cell(0)))

  test("a fork inside a database shared transaction is refused and rolls the scope back; one outside writes"):
    TestDatabase.scratch("shared-scope-fork") { settings =>
      TestDatabase.opened(settings, Instance.Holder("shared-scope-fork")) { database =>
        val probe = DatabaseProbe(database.transactor)
        assertEquals(probe.prepared, Right(0))
        forkInside(probe)
      }
    }

  test("a memory binding stays on its opening thread while bound threads park on shared carriers"):
    val memory = SharedMemory()
    interleaved(MemoryProbe(memory, memory.cell(0)), pairs = 16, rounds = 4000)

  test("a database binding stays on its opening thread while bound threads park on shared carriers"):
    TestDatabase.scratch("shared-scope-carriers") { settings =>
      TestDatabase.opened(settings, Instance.Holder("shared-scope-carriers")) { database =>
        interleaved(DatabaseProbe(database.transactor), pairs = 2, rounds = 3000)
      }
    }

  test("memory shared bindings end after success, refusal and exception on concurrent workers"):
    val memory = SharedMemory()
    exercise(MemoryProbe(memory, memory.cell(0)))

  test("database shared bindings end after success, refusal and exception on concurrent workers"):
    TestDatabase.scratch("shared-scope-workers") { settings =>
      TestDatabase.opened(settings, Instance.Holder("shared-scope-workers")) { database =>
        exercise(DatabaseProbe(database.transactor))
      }
    }
