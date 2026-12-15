package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Instance, Schema, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql
import munit.FunSuite

final class StoredPlansSuite extends FunSuite:
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  test("remembered decisions are read completely in code-point order through the planning service"):
    TestDatabase.scratch("stored-plans") { settings =>
      TestDatabase.opened(settings, Instance.Holder("stored-plans")) { database =>
        val _ = value(database.migrate())
        val _ = value(database.transactor.write {
          val _ =
            sql"INSERT INTO merge_decisions (issue_id, decision) VALUES ('S-z', 'map:zzhome1995_walls'), ('S-a', 'keep-left')".update.written
          Right(())
        })
        val history = MergeHistory(database.transactor, StoredPlans())
        val before = value(history.snapshot)
        assertEquals(
          before.remembered,
          Map(
            PlanQuestions.Id("S-a") -> PlanQuestions.Choice(PlanQuestions.Alternative.KeepLeft, None),
            PlanQuestions.Id("S-z") -> PlanQuestions.Choice(
              PlanQuestions.Alternative.Map,
              Some(PlanRelabels.Label("zzhome1995_walls"))
            )
          )
        )
        assertEquals(value(history.snapshot), before)
      }
    }

  test("a malformed remembered decision refuses the snapshot at its stored column"):
    TestDatabase.scratch("stored-plans-invalid") { settings =>
      TestDatabase.opened(settings, Instance.Holder("stored-plans-invalid")) { database =>
        val _ = value(database.migrate())
        val _ = value(database.transactor.write {
          val _ = sql"INSERT INTO merge_decisions (issue_id, decision) VALUES ('S-invalid', 'map: ')".update.written
          Right(())
        })
        val history = MergeHistory(database.transactor, StoredPlans())
        assertEquals(
          history.snapshot.left.toOption.map(_.toVector),
          Some(
            Vector(
              DatabaseProblem.Unreadable(Schema.Table("merge_decisions"), Schema.Column("decision"))
            )
          )
        )
      }
    }
