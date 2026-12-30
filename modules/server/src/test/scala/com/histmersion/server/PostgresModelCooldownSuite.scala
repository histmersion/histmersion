package com.histmersion
package server

import domain.automation.models.{ModelCooldownService, PostgresModelCooldownRepository, Spend}
import util.database.{DatabaseProblem, Instance, Schema, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

import java.time.{Clock, Instant, ZoneOffset}

import scala.concurrent.duration.Duration

final class PostgresModelCooldownSuite extends ModelCooldownServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withCooldowns[A](use: ModelCooldownService => A): A =
    TestDatabase.scratch("model_cooldowns") { settings =>
      TestDatabase.opened(settings, Instance.Holder("model-cooldowns")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(ModelCooldownService(database.transactor, PostgresModelCooldownRepository()))
      }
    }

  test("a stored model that does not read is unreadable, never skipped"):
    TestDatabase.scratch("model_cooldowns_unreadable") { settings =>
      TestDatabase.opened(settings, Instance.Holder("model-cooldowns-unreadable")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write(
          Right(
            sql"""INSERT INTO model_cooldowns (model, until_at, since_at)
                  VALUES ('nocolon', '2026-12-20T13:00:00Z', '2026-12-20T11:00:00Z')""".update.written
          )
        )
        assertEquals(seeded, Right(1))
        val now = Spend.At.now(Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC))
        assertEquals(
          ModelCooldownService(database.transactor, PostgresModelCooldownRepository())
            .cooling(now)
            .left
            .map(_.toVector),
          Left(
            Vector(
              DatabaseProblem.Unreadable(table = Schema.Table("model_cooldowns"), column = Schema.Column("model"))
            )
          )
        )
      }
    }
