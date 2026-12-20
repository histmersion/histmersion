package com.histmersion
package server

import domain.automation.models.{ModelRef, PostgresSpendHistory, Spend, Spending}
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

import scala.concurrent.duration.Duration

final class PostgresSpendHistorySuite extends FunSuite:
  override def munitTimeout: Duration = Duration(5, "min")

  private def opened[A](use: Transactor => A): A =
    TestDatabase.scratch("spend_history") { settings =>
      TestDatabase.opened(settings, Instance.Holder("spend-history")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(database.transactor)
      }
    }

  private def step(job: String, seq: Int, kind: String, model: String, finished: String, usd: String)(using
      domain.kernel.database.WriteTx
  ): Unit =
    val at = Instant.parse(finished)
    val price = BigDecimal(usd)
    val _ = sql"""INSERT INTO agent_steps (job_id, seq, attempt, name, kind, status, model, tokens_in, tokens_out,
                                           cost_usd, started_at, finished_at)
                  VALUES ($job, $seq, 1, 'step', $kind, 'done', $model, 100, 50, $price, $at, $at)""".update.written

  test("the spends read back at start are the model steps since the earliest window, in a total order"):
    opened { transactor =>
      val written: Either[Problems, Unit] = transactor.write {
        val unknown = """{"kind": "unknown"}"""
        Vector("b-run", "a-run").foreach { id =>
          val _ =
            sql"""INSERT INTO jobs (id, kind, status, creator) VALUES ($id, 'agent', 'done', $unknown::jsonb)""".update.written
        }
        step(
          job = "b-run",
          seq = 1,
          kind = "llm",
          model = "anthropic:sonnet",
          finished = "2026-12-20T10:00:00Z",
          usd = "0.5"
        )
        step(job = "a-run", seq = 2, kind = "llm", model = "openai:m", finished = "2026-12-20T10:00:00Z", usd = "0.25")
        step(job = "a-run", seq = 1, kind = "llm", model = "openai:m", finished = "2026-11-01T10:00:00Z", usd = "9")
        step(job = "a-run", seq = 3, kind = "code", model = "openai:m", finished = "2026-12-20T11:00:00Z", usd = "0")
        Right(())
      }
      assert(written.isRight, written.toString)
      val since = Spend.At.now(Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC))
      val read =
        transactor.read(PostgresSpendHistory().since(since)).fold(problems => fail(problems.toString), identity)
      assertEquals(read.map(_.model), Vector(ModelRef.Wire("openai:m"), ModelRef.Wire("anthropic:sonnet")))
      assertEquals(read.map(_.usd.toString), Vector("0.250000", "0.500000"))
      assertEquals(read.map(_.usage.input.toString), Vector("100", "100"))
      assert(
        read.forall((each: Spending.Step) =>
          each.at == Spend.At.now(Clock.fixed(Instant.parse("2026-12-20T10:00:00Z"), ZoneOffset.UTC))
        )
      )
    }
