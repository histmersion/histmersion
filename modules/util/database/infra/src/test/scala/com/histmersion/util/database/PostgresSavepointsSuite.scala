package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import munit.FunSuite

final class PostgresSavepointsSuite extends FunSuite:
  private def refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)

  test("a savepoint rolls back owner writes and swallowed refusals while retaining the outer transaction"):
    TestDatabase.scratch("savepoints", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("savepoints")) { database =>
        val transactions = database.transactor
        def add(value: Int): Either[Problems, Unit] = transactions.write {
          val _ = sql"INSERT INTO savepoint_probe (n) VALUES ($value)".update.written
          Right(())
        }
        def values: Either[Problems, Vector[Int]] =
          transactions.read(sql"SELECT n FROM savepoint_probe ORDER BY n".query[Int].rows)
        assertEquals(
          transactions.write {
            val _ = sql"CREATE TABLE savepoint_probe (n integer PRIMARY KEY)".update.written
            Right(())
          },
          Right(())
        )
        assertEquals(
          transactions.atomically {
            for
              _ <- add(1)
              attempted <- transactions.attempt {
                val _ = add(2)
                val _ = transactions.write[Unit](Left(refused))
                Right(())
              }
              _ = assertEquals(attempted, Left(refused))
              _ <- add(3)
            yield ()
          },
          Right(())
        )
        assertEquals(values, Right(Vector(1, 3)))
        assertEquals(
          transactions.atomically[Unit] {
            assertEquals(transactions.attempt(add(4)), Right(Right(())))
            Left(refused)
          },
          Left(refused)
        )
        assertEquals(values, Right(Vector(1, 3)))
        val _ = intercept[IllegalArgumentException] {
          transactions.atomically {
            val _ = add(5)
            transactions.attempt {
              val _ = add(6)
              throw IllegalArgumentException("crashed")
            }
          }
        }
        assertEquals(values, Right(Vector(1, 3)))
        assertEquals(transactions.attempt(add(7)), Right(Right(())))
        assertEquals(values, Right(Vector(1, 3, 7)))
      }
    }
