package com.histmersion
package config.automation

import domain.automation.approvals.ApprovalService

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class ApprovalConfigSuite extends FunSuite:
  private def read(wait: String, note: String = "2000") = ApprovalConfig
    .read(
      ConfigFactory.parseString(
        s"histmersion.agents.approvals { list-limit = 50, list-most = 500, note-limit = $note, auto-wait = $wait }"
      )
    )
    .map(_.settings)

  test("approval limits and the optional deadline are explicit live settings"):
    assertEquals(
      read(wait = "null"),
      Right(
        ApprovalService.Settings(
          ApprovalService.Limits(
            page = ApprovalService.Size(50),
            most = ApprovalService.Size(500),
            note = ApprovalService.Size(2000)
          ),
          None
        )
      )
    )
    assertEquals(read(wait = "120").map(_.autoWait), Right(Some(Duration.ofSeconds(120))))
    assertEquals(read(wait = "0").map(_.autoWait), Right(None))

  test("negative waits and nonpositive limits are refused"):
    assert(read(wait = "-1").isLeft)
    assert(read(wait = "null", note = "0").isLeft)
