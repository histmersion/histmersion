package com.histmersion
package domain.library.stored

import domain.automation.agents.Checkpoint
import domain.library.Citekey
import domain.library.acquisition.Work
import domain.library.workflows.CurrencyCheck
import util.jobs.RunJobs

import munit.FunSuite

final class WorkflowCheckpointsSuite extends FunSuite:
  test("currency checkpoints read retained JSON shapes and round trip their canonical values"):
    val codecs = WorkflowCheckpoints.currency
    val target = CurrencyCheck.Target(Citekey("zqold2000_claim"), Some(Work.Doi("10.5555/zq.claim")))
    val targets = Vector(target, CurrencyCheck.Target(Citekey("zqnew2020_reply"), None))
    assertEquals(
      codecs.targets.read(Checkpoint.Output("[{\"citekey\":\"zqold2000_claim\",\"doi\":\"10.5555/zq.claim\"}]")),
      Right(Vector(target))
    )
    assertEquals(codecs.targets.read(codecs.targets.write(targets)), Right(targets))
    val assessed = CurrencyCheck.Assessed(CurrencyCheck.Assessed.Checked(1), Vector(target.citekey))
    assertEquals(
      codecs.assessed.read(Checkpoint.Output("{\"checked\":1,\"retracted\":[\"zqold2000_claim\"]}")),
      Right(assessed)
    )
    assertEquals(codecs.assessed.read(codecs.assessed.write(assessed)), Right(assessed))
    val followed = CurrencyCheck.Followed(
      CurrencyCheck.Followed.Citing(3),
      CurrencyCheck.Followed.Proposed(1),
      CurrencyCheck.Followed.Queued(2)
    )
    assertEquals(
      codecs.followed.read(Checkpoint.Output("{\"citing\":3,\"proposed\":1,\"queued\":2}")),
      Right(followed)
    )
    assertEquals(codecs.followed.read(codecs.followed.write(followed)), Right(followed))
    val line = RunJobs.Progress("currency-check goal zq-goal: complete")
    assertEquals(codecs.closed.read(Checkpoint.Output("\"currency-check goal zq-goal: complete\"")), Right(line))
    assertEquals(codecs.closed.read(codecs.closed.write(line)), Right(line))

  test("unreadable checkpoints fail instead of substituting an empty workflow result"):
    val codecs = WorkflowCheckpoints.currency
    assert(codecs.targets.read(Checkpoint.Output("null")).isLeft)
    assert(codecs.targets.read(Checkpoint.Output("[{\"doi\":\"10.5555/zq.claim\"}]")).isLeft)
    assert(codecs.assessed.read(Checkpoint.Output("{\"checked\":\"bad\"}")).isLeft)
    assert(codecs.followed.read(Checkpoint.Output("{broken")).isLeft)
    assert(codecs.closed.read(Checkpoint.Output("{}")).isLeft)
