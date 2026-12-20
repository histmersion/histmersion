package com.histmersion
package util.database

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresSharedTransactionSuite extends SharedTransactionContract:
  protected def fixture(use: SharedTransactionContract.Fixture => Unit): Unit =
    TestDatabase.scratch("shared-transactions", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("shared-transactions")) { database =>
        val transactor = database.transactor
        assertEquals(
          transactor.write {
            val _ =
              sql"CREATE TABLE shared_probe (feature text NOT NULL, n integer NOT NULL, PRIMARY KEY(feature, n))".update.written
            Right(())
          },
          Right(())
        )
        use(
          SharedTransactionContract.Fixture(
            transactor,
            first = PostgresFeature(transactor, "first"),
            second = PostgresFeature(transactor, "second")
          )
        )
      }
    }

  final private class PostgresFeature(transactor: Transactor & SharedTransactor, feature: String)
      extends SharedTransactionContract.Feature:
    def add(value: Int): Either[Problems, Unit] = transactor.write {
      val _ = sql"INSERT INTO shared_probe(feature, n) VALUES ($feature, $value)".update.written
      Right(())
    }

    def values: Vector[Int] =
      transactor
        .read(sql"SELECT n FROM shared_probe WHERE feature = $feature ORDER BY n".query[Int].rows)
        .fold(problems => fail(problems.toString), identity)

    def snapshotValues: Vector[Int] =
      transactor
        .snapshot(sql"SELECT n FROM shared_probe WHERE feature = $feature ORDER BY n".query[Int].rows)
        .fold(problems => fail(problems.toString), identity)

    def refuse(problems: Problems): Either[Problems, Unit] = transactor.write(Left(problems))
    def missing(problems: Problems): Either[Problems, Unit] = transactor.read(Left(problems))
    def composedRefusal(problems: Problems): Either[Problems, Unit] = transactor.atomically {
      val _ = add(1)
      Left(problems)
    }
    def readOnlyRefusal(problems: Problems): Either[Problems, Unit] = transactor.readOnly(Left(problems))
    private def committedChild: Either[Problems, Unit] = transactor.atomically(add(1))
    def ordinaryRefusal(problems: Problems): Either[Problems, Unit] = transactor.write {
      val _ = committedChild
      Left(problems)
    }

  test("a shared read-only scope uses one repeatable-read database snapshot"):
    TestDatabase.scratch("shared-snapshot-isolation", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("shared-snapshot-isolation")) { database =>
        val transactor = database.transactor
        val result = transactor.readOnly {
          transactor.read(sql"SELECT current_setting('transaction_isolation')".query[String].rows)
        }
        assertEquals(result, Right(Vector("repeatable read")))
      }
    }
