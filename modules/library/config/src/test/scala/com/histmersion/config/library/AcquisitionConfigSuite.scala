package com.histmersion
package config.library

import domain.automation.subjects.Approval
import domain.kernel.paging.Paging
import domain.library.acquisition.Verdict

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class AcquisitionConfigSuite extends FunSuite:
  test("research decisions follow checked and auto settings, with manual approvals waiting for a person"):
    val root = ConfigFactory.parseString(
      "histmersion.agents.approvals { article-plan = auto, goal-plan = checked, article-publish = manual }"
    )
    val modes = OpenWorkConfig.read(root).getOrElse(fail("modes")).automatic
    assertEquals(
      modes,
      Set(
        Approval.Kind("article-plan"),
        Approval.Kind("goal-plan")
      )
    )

  test("research verdict intervals read the existing recheck settings"):
    val root = ConfigFactory.parseString(
      "histmersion.acquire.recheck { every-days = 7, retry-hours = 6, give-up-checks = 5, give-up-days = 14 }"
    )
    assertEquals(
      AcquisitionConfig.settings(root).map(_.verdicts),
      Right(
        Verdict.Settings(
          every = Duration.ofDays(7L),
          retry = Duration.ofHours(6L),
          giveUpChecks = Verdict.Failures(5),
          giveUpAfter = Duration.ofDays(14L)
        )
      )
    )

  test("a nonpositive interval is refused at configuration decoding"):
    val root = ConfigFactory.parseString(
      "histmersion.acquire.recheck { every-days = 0, retry-hours = 6, give-up-checks = 5, give-up-days = 14 }"
    )
    assert(AcquisitionConfig.settings(root).isLeft)

  test("candidate pages use the existing search default and hard maximum"):
    val root = ConfigFactory.parseString("histmersion.limits { search = 20, max-page = 500 }")
    val limits = CandidateLimitsConfig.settings(root).getOrElse(fail("limits")).limits
    assertEquals(limits.size(None), Paging.Size(20))
    assertEquals(limits.size(Some(Paging.Asked(999))), Paging.Size(500))
