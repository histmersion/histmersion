package com.histmersion.util.database

import com.histmersion.domain.kernel.problem.Problem
import munit.FunSuite

final class ReadOnlyStatementsSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("read-only-statements-suite")

  private def limits: Statement.Limits =
    Statement.Limits(timeout = Statement.Timeout(200), rows = Statement.Rows(3), cellChars = Statement.CellChars(10))

  private def answers[A](use: (String => Either[Vector[Problem], Statement.Result]) => A): A =
    TestDatabase.scratch("readonly") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val statements = ReadOnlyStatements(database.dataSource, limits)
        use(text =>
          Statement
            .single(Statement.Asked.of(text))
            .flatMap(statements.run)
            .left
            .map(_.toVector)
        )
      }
    }

  private def failed(answer: Either[Vector[Problem], Statement.Result]): String = answer match
    case Left(Vector(Statement.Problem.Failed(fault))) => fault.detail.fold("")(_.toString)
    case other                                         => fail("expected a failed statement", clues(other))

  test("a read answers its columns and rows, a NULL as nothing, a long cell cut with its length"):
    answers { run =>
      assertEquals(
        run("SELECT 1 AS one, NULL::text AS nothing, repeat('x', 25) AS long"),
        Right(
          Statement.Result(
            Vector(Statement.Column("one"), Statement.Column("nothing"), Statement.Column("long")),
            Vector(Vector(Some(Statement.Cell("1")), None, Some(Statement.Cell("xxxxxxxxxx… (+15 chars)")))),
            Statement.Completeness.Complete
          )
        )
      )
    }

  test("the rows stop at the cap and the answer says it was cut; at the cap exactly it is complete"):
    answers { run =>
      assertEquals(
        run("SELECT n FROM generate_series(1, 10) AS n").map(result => (result.rows.length, result.completeness)),
        Right((3, Statement.Completeness.Truncated))
      )
      assertEquals(
        run("SELECT n FROM generate_series(1, 3) AS n").map(_.completeness),
        Right(Statement.Completeness.Complete)
      )
    }

  test("a write is refused inside the read-only transaction, however it is dressed as a read"):
    answers { run =>
      assert(failed(run("INSERT INTO ui_seen (board, seen_at) VALUES ('x', now())")).contains("read-only"))
      assert(
        failed(run("WITH gone AS (DELETE FROM ui_seen RETURNING board) SELECT count(*) FROM gone")).contains(
          "read-only"
        )
      )
      assert(failed(run("CREATE TABLE zq_escape (id int)")).contains("read-only"))
    }

  test("a statement that runs past the timeout is cancelled"):
    answers(run => assert(failed(run("SELECT pg_sleep(2)")).contains("statement timeout")))
