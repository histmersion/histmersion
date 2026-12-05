package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Outcome
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

abstract class OriginServiceContract extends FunSuite:
  protected def withService[A](origin: Option[Origin])(use: OriginService => A): A

  private def origin: Origin =
    Origin(
      id = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L)),
      label = Some(Origin.Label("here")),
      created = Record.Time.of(Clock.fixed(Instant.parse("2026-12-04T10:15:30Z"), ZoneOffset.UTC))
    )

  test("the instance's origin is read as it is recorded, the same on every read"):
    withService(Some(origin)) { origins =>
      assertEquals(origins.here(), Right(origin))
      assertEquals(origins.here(), Right(origin))
    }

  test("an instance with no origin recorded is a fault, never an origin made up"):
    withService(None) { origins =>
      assertEquals(origins.here().left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.Fault)))
      assertEquals(origins.here().left.map(_.toVector), Left(Vector(Origin.Problem.Unset)))
    }
