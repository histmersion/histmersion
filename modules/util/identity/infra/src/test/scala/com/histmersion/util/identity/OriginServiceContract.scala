package com.histmersion
package util.identity

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Outcome
import util.database.{DatabaseProblem, SharedTransactor}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

abstract class OriginServiceContract extends FunSuite:
  protected def withScope[A](origin: Option[Origin])(use: (OriginService, SharedTransactor) => A): A
  private def withService[A](origin: Option[Origin])(use: OriginService => A): A =
    withScope(origin)((service, _) => use(service))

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

  test("label updates compare the previous value and preserve identity and creation time"):
    withService(Some(origin)) { origins =>
      given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
      val changed = origins
        .label(expected = origin.label, label = Some(Origin.Label("there")))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(changed.id, origin.id)
      assertEquals(changed.created, origin.created)
      assertEquals(changed.label, Some(Origin.Label("there")))
      assertEquals(
        origins.label(expected = origin.label, label = None).left.map(_.head),
        Left(Origin.Problem.ConcurrentLabel)
      )
      assertEquals(origins.here(), Right(changed))
      assertEquals(origins.label(expected = changed.label, label = None).map(_.label), Right(None))
    }

  test("a label write never creates an absent instance"):
    withService(None) { origins =>
      given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
      assertEquals(
        origins.label(expected = None, label = Some(Origin.Label("there"))).left.map(_.head),
        Left(Origin.Problem.ConcurrentLabel)
      )
      assertEquals(origins.here().left.map(_.head), Left(Origin.Problem.Unset))
    }

  test("a label shares the ambient transaction and an outer refusal rolls it back"):
    withScope(Some(origin)) { (origins, scope) =>
      given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
      val refused = NonEmptyVector.one(DatabaseProblem.Quiescing)
      val answer = scope.atomically {
        for
          changed <- origins.label(expected = origin.label, label = Some(Origin.Label("staged")))
          _ = assertEquals(origins.here(), Right(changed))
          rejected <- Left(refused)
        yield rejected
      }
      assertEquals(answer, Left(refused))
      assertEquals(origins.here(), Right(origin))
    }

  test("a label cannot upgrade an ambient planning snapshot to a write"):
    withScope(Some(origin)) { (origins, scope) =>
      given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
      val _ = intercept[IllegalStateException](scope.readOnly {
        origins.label(expected = origin.label, label = Some(Origin.Label("forbidden")))
      })
      assertEquals(origins.here(), Right(origin))
    }
