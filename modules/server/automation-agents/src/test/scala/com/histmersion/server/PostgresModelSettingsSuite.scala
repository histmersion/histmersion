package com.histmersion
package server

import domain.automation.models.{Allowance, ModelSettingsService, PostgresModelSettingsRepository}
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

import scala.concurrent.duration.Duration

final class PostgresModelSettingsSuite extends ModelSettingsServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  private def opened[A](use: (ModelSettingsService, Transactor) => A): A =
    TestDatabase.scratch("model_settings") { settings =>
      TestDatabase.opened(settings, Instance.Holder("model-settings")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(ModelSettingsService(database.transactor, PostgresModelSettingsRepository()), database.transactor)
      }
    }

  protected def withSettings[A](use: ModelSettingsService => A): A = opened((settings, _) => use(settings))

  private def stored(transactor: Transactor, target: String, limits: String, reserve: Int): Unit =
    val inserted: Either[Problems, Int] = transactor.write {
      Right(
        sql"""INSERT INTO agent_allowances (target, limits, reserve_pct) VALUES ($target, $limits::jsonb, $reserve)""".update.written
      )
    }
    val _ = inserted.getOrElse(fail("the allowance row was not written"))

  test("a stored allowance whose limits no longer read is kept as unreadable, so it blocks what it covers"):
    opened { (settings, transactor) =>
      stored(transactor, target = "local:x", limits = """[{"amount":0.1,"measure":"tokens","window":"ne_"}]""", 0)
      stored(transactor, target = "local:y", limits = """[{"amount":-44.9,"measure":"tokens","window":"5h"}]""", 0)
      stored(transactor, target = "local:z", limits = """[{"amount":5,"measure":"usd","window":"day"}]""", 20)
      stored(transactor, target = "nothing", limits = "[]", 0)
      val read = settings.saved.fold(problems => fail(problems.toString), identity).allowances
      assertEquals(
        read.map(saved => (saved.target, saved.read.isLeft)),
        Vector(
          (Allowance.Target.Wire("local:x"), true),
          (Allowance.Target.Wire("local:y"), true),
          (Allowance.Target.Wire("local:z"), false),
          (Allowance.Target.Wire("nothing"), true)
        )
      )
    }
