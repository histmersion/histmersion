package com.histmersion.domain.library.findings

import com.histmersion.domain.library.citations.Edge
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant
import munit.FunSuite

final class CreationTimeSuite extends FunSuite:
  import CreationTimeSuite.Moment

  test("a finding's creation time is shown to the second, its fraction dropped, never rounded up"):
    assertEquals(
      Finding.Time.lift.carried(Moment.at("2026-12-05T00:33:05.937427Z")).toTheSecond,
      Finding.Time.lift.carried(Moment.at("2026-12-05T00:33:05Z"))
    )

  test("an edge's creation time is shown to the second; a whole second stays as it is"):
    assertEquals(
      Edge.Time.lift.carried(Moment.at("2026-12-05T00:33:05.000001Z")).toTheSecond,
      Edge.Time.lift.carried(Moment.at("2026-12-05T00:33:05Z"))
    )
    assertEquals(
      Edge.Time.lift.carried(Moment.at("1999-01-01T00:00:00Z")).toTheSecond,
      Edge.Time.lift.carried(Moment.at("1999-01-01T00:00:00Z"))
    )

object CreationTimeSuite:
  object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))
