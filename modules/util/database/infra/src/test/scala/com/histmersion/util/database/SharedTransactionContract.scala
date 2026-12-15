package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite

trait SharedTransactionContract extends FunSuite:
  protected def fixture(use: SharedTransactionContract.Fixture => Unit): Unit

  private def refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)

  test("two services commit together and read their staged changes"):
    fixture { f =>
      assertEquals(
        f.scope.atomically {
          for
            _ <- f.first.add(1)
            _ <- f.second.add(2)
          yield (f.first.values, f.second.values)
        },
        Right((Vector(1), Vector(2)))
      )
      assertEquals((f.first.values, f.second.values), (Vector(1), Vector(2)))
    }

  test("a returned Left rolls back both services"):
    fixture { f =>
      assertEquals(
        f.scope.atomically {
          for
            _ <- f.first.add(1)
            _ <- f.second.add(2)
            result <- Left(refused)
          yield result
        },
        Left(refused)
      )
      assertEquals((f.first.values, f.second.values), (Vector.empty, Vector.empty))
    }

  test("an exception rolls back both services"):
    fixture { f =>
      val _ = intercept[IllegalArgumentException] {
        f.scope.atomically {
          val _ = f.first.add(1)
          val _ = f.second.add(2)
          throw IllegalArgumentException("refused")
        }
      }
      assertEquals((f.first.values, f.second.values), (Vector.empty, Vector.empty))
    }

  test("a nested scope joins and cannot commit independently"):
    fixture { f =>
      val answer = f.scope.atomically {
        for
          _ <- f.first.add(1)
          _ <- f.scope.atomically(f.second.add(2))
          result <- Left(refused)
        yield result
      }
      assertEquals(answer, Left(refused))
      assertEquals((f.first.values, f.second.values), (Vector.empty, Vector.empty))
    }

  test("a failed nested scope poisons the outer scope even when handled"):
    fixture { f =>
      assertEquals(
        f.scope.atomically {
          val _ = f.first.add(1)
          val _ = f.scope.atomically[Unit](Left(refused))
          f.second.add(2)
        },
        Left(refused)
      )
      assertEquals((f.first.values, f.second.values), (Vector.empty, Vector.empty))
    }

  test("a failed service write poisons the scope even when its Left is handled"):
    fixture { f =>
      assertEquals(
        f.scope.atomically {
          val _ = f.first.add(1)
          val _ = f.second.refuse(refused)
          Right(())
        },
        Left(refused)
      )
      assertEquals((f.first.values, f.second.values), (Vector.empty, Vector.empty))
    }

  test("a successful nested scope joins the outer commit"):
    fixture { f =>
      assertEquals(
        f.scope.atomically {
          for
            _ <- f.first.add(1)
            _ <- f.scope.atomically(f.second.add(2))
          yield ()
        },
        Right(())
      )
      assertEquals((f.first.values, f.second.values), (Vector(1), Vector(2)))
    }

  test("a handled read refusal does not turn a successful scope into a failed write"):
    fixture { f =>
      assertEquals(
        f.scope.atomically {
          val _ = f.first.add(1)
          val _ = f.second.missing(refused)
          Right(())
        },
        Right(())
      )
      assertEquals(f.first.values, Vector(1))
    }

  test("a caught nested exception still rolls back the outer scope"):
    fixture { f =>
      val _ = intercept[IllegalArgumentException] {
        f.scope.atomically {
          val _ = f.first.add(1)
          try f.scope.atomically[Unit](throw IllegalArgumentException("refused"))
          catch case _: IllegalArgumentException => f.second.add(2)
        }
      }
      assertEquals((f.first.values, f.second.values), (Vector.empty, Vector.empty))
    }

  test("reads join a read-only scope"):
    fixture { f =>
      assertEquals(f.first.add(1), Right(()))
      assertEquals(f.scope.readOnly(Right(f.first.values)), Right(Vector(1)))
    }

  test("snapshot reads join staged writes and publish nothing when the shared scope rolls back"):
    fixture { f =>
      assertEquals(
        f.scope.atomically {
          val _ = f.first.add(1)
          val _ = f.second.add(2)
          assertEquals(f.first.snapshotValues, Vector(1))
          assertEquals(f.second.snapshotValues, Vector(2))
          Left(refused)
        },
        Left(refused)
      )
      assertEquals(f.first.values, Vector.empty)
      assertEquals(f.second.values, Vector.empty)
    }

  test("a write cannot upgrade a read-only scope"):
    fixture { f =>
      val _ = intercept[IllegalStateException](f.scope.readOnly(f.first.add(1)))
      assertEquals(f.first.values, Vector.empty)
    }

  test("a nested write scope cannot upgrade a read-only scope"):
    fixture { f =>
      val _ = intercept[IllegalStateException](f.scope.readOnly(f.scope.atomically(f.first.add(1))))
      assertEquals(f.first.values, Vector.empty)
    }

  test("a read-only scope refuses a write that would return a refusal without changing state"):
    fixture { f =>
      val _ = intercept[IllegalStateException](f.scope.readOnly(f.first.refuse(refused)))
      assertEquals(f.first.values, Vector.empty)
    }

  test("standalone service writes retain immediate publication"):
    fixture { f =>
      assertEquals(f.first.add(1), Right(()))
      assertEquals(f.second.add(2), Right(()))
      assertEquals((f.first.values, f.second.values), (Vector(1), Vector(2)))
    }

  test("a standalone composed service call rolls back its earlier write"):
    fixture { f =>
      assertEquals(f.first.composedRefusal(refused), Left(refused))
      assertEquals(f.first.values, Vector.empty)
    }

  test("a failed nested read-only operation marks the surrounding scope for rollback"):
    fixture { f =>
      assertEquals(
        f.scope.atomically {
          val _ = f.first.add(1)
          val _ = f.second.readOnlyRefusal(refused)
          Right(())
        },
        Left(refused)
      )
      assertEquals(f.first.values, Vector.empty)
    }

  test("an ordinary transaction outside a shared scope preserves an independent child commit"):
    fixture { f =>
      assertEquals(f.first.ordinaryRefusal(refused), Left(refused))
      assertEquals(f.first.values, Vector(1))
    }

object SharedTransactionContract:
  trait Feature:
    def add(value: Int): Either[Problems, Unit]
    def refuse(problems: Problems): Either[Problems, Unit]
    def missing(problems: Problems): Either[Problems, Unit]
    def composedRefusal(problems: Problems): Either[Problems, Unit]
    def readOnlyRefusal(problems: Problems): Either[Problems, Unit]
    def ordinaryRefusal(problems: Problems): Either[Problems, Unit]
    def values: Vector[Int]
    def snapshotValues: Vector[Int]

  final case class Fixture(scope: SharedTransactor, first: Feature, second: Feature)
