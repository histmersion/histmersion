package com.histmersion
package server

import domain.automation.agents.{Checkpoint, Engine, RunSteps, RunWatchdog}
import kernel.boundary.text.Show.shown
import util.jobs.stored.StoredEntry
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

final class RunErrorsSuite extends FunSuite:
  test("new interruption, cancellation and watchdog entries equal the frozen engine's complete errors"):
    val former = DataOracle
      .resource("m9/frozen/automation/runs/AgentEngineSuite.txt")
      .linesIterator
      .filter(_.startsWith("jobs "))
      .flatMap(line => DataOracle.field(DataOracle.json(line.stripPrefix("jobs ")), "error").asArray.filter(_.nonEmpty))
      .map(entries =>
        StoredEntry.canonical(writeToString(Json.fromValues(entries))).getOrElse(fail("invalid frozen error"))
      )
      .toVector
    val errors = RunErrors(ServerAnswers(), ids = RunServiceContract.ids(LeaseServiceContract.moving))
    val silent = RunWatchdog.Stalled(
      Checkpoint.Seq(1),
      RunWatchdog.Minutes(36L),
      RunWatchdog.Times(2),
      RunWatchdog.Maximum(3)
    )
    val stopped = RunWatchdog.Stalled(
      Checkpoint.Seq(1),
      RunWatchdog.Minutes(36L),
      RunWatchdog.Times(3),
      RunWatchdog.Maximum(3)
    )
    Vector(
      errors.halted(RunSteps.Halt.Cancel),
      errors.halted(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Interrupted))),
      errors.halted(RunSteps.Halt.Pause(NonEmptyVector.one(silent))),
      errors.halted(RunSteps.Halt.Fail(NonEmptyVector.one(stopped)))
    ).foreach { entry =>
      val normalized = StoredEntry
        .canonical(entry.shown.replace("no sign of life for 36 min", "no sign of life for N min"))
        .getOrElse(fail("the new error was not a stored entry"))
      assert(former.contains(normalized), s"no complete frozen error matched ${entry.shown}")
    }
