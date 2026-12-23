package com.histmersion
package server

import domain.automation.agents.RunSelection
import domain.automation.models.{Billing, Spending}
import domain.automation.scheduler.{ModelStanding, Pass}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite

final class ModelStandingCellSuite extends FunSuite:
  test("a plan-billed pick reads as usable on its pool; a starved or unreadable role as starved"):
    assertEquals(
      ModelStandingCell.read(Right(RunSelection.Viewed.Picked(Billing.Plan(Billing.Pool("claude-plan"))))),
      ModelStanding.Reading.Usable(Some(Pass.Pool("claude-plan")))
    )
    assertEquals(ModelStandingCell.read(Right(RunSelection.Viewed.Starved)), ModelStanding.Reading.Starved)
    val unreadable: Problems = NonEmptyVector.one(Spending.Problem.Unconfigured)
    assertEquals(ModelStandingCell.read(Left(unreadable)), ModelStanding.Reading.Starved)

  test("a fresh cell holds no reading, so nothing is starved before the first tick"):
    assertEquals(ModelStandingCell().current, ModelStanding.none)
