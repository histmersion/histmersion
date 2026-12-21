package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite

final class SavepointsSuite extends FunSuite:
  private def refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)

  test("a failed savepoint restores both an enlisted cell and a newly written cell, retaining earlier work"):
    val memory = SharedMemory()
    val first = memory.cell(0)
    val second = memory.cell(0)
    val answer = memory.atomically {
      first.set(1)
      val attempted = memory.attempt {
        first.set(2)
        second.set(3)
        Left(refused)
      }
      assertEquals(attempted, Right(Left(refused)))
      assertEquals(first.get(), 1)
      assertEquals(second.get(), 0)
      second.set(4)
      Right(5)
    }
    assertEquals(answer, Right(5))
    assertEquals((first.get(), second.get()), (1, 4))

  test("a swallowed failure of a participating service still rolls back the savepoint"):
    val memory = SharedMemory()
    val cell = memory.cell(0)
    assertEquals(
      memory.atomically {
        val attempted = memory.attempt {
          val _ = cell.joined[Unit] {
            cell.set(1)
            Left(refused)
          }
          Right(2)
        }
        assertEquals(attempted, Right(Left(refused)))
        Right(cell.get())
      },
      Right(0)
    )

  test("a successful savepoint remains part of the outer transaction's rollback"):
    val memory = SharedMemory()
    val cell = memory.cell(0)
    assertEquals(
      memory.atomically[Unit] {
        assertEquals(
          memory.attempt {
            cell.set(1)
            Right(())
          },
          Right(Right(()))
        )
        Left(refused)
      },
      Left(refused)
    )
    assertEquals(cell.get(), 0)

  test("a crash rolls back the outer transaction and ends the savepoint binding"):
    val memory = SharedMemory()
    val cell = memory.cell(0)
    val _ = intercept[IllegalArgumentException] {
      memory.atomically {
        cell.set(1)
        memory.attempt {
          cell.set(2)
          throw IllegalArgumentException("crashed")
        }
      }
    }
    assertEquals(cell.get(), 0)
    assertEquals(memory.attempt(Right(3)), Right(Right(3)))

  test("nested savepoints restore the immediately enclosing state"):
    val memory = SharedMemory()
    val cell = memory.cell(0)
    assertEquals(
      memory.atomically {
        cell.set(1)
        memory.attempt {
          cell.set(2)
          assertEquals(
            memory.attempt {
              cell.set(3)
              Left(refused)
            },
            Right(Left(refused))
          )
          assertEquals(cell.get(), 2)
          Right(())
        }
      },
      Right(Right(()))
    )
    assertEquals(cell.get(), 2)
