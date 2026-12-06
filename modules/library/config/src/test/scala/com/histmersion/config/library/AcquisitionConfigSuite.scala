package com.histmersion.config.library

import com.histmersion.domain.library.acquisition.Verdict
import com.histmersion.domain.kernel.paging.Paging
import java.time.Duration
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class AcquisitionConfigSuite extends FunSuite:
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
