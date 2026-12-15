package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.maintenance.Permit
import util.database.{DatabaseProblem, Instance, SharedMemory, SharedTransactor, TestDatabase}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

import scala.caps.SharedCapability

final class SessionContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory

  final private class World(val service: Session.Service, val scope: SharedTransactor, val permit: Permit)
      extends SharedCapability

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-15T12:13:14.123456789Z"), ZoneOffset.UTC)
  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def writeGrant: Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
  private def bundle: Bundle.Digest = Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
  private def other: Bundle.Digest = Bundle.Digest("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
  private def refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def resolutions: Resolution = Resolution(
    Vector(
      PlanQuestions.Answer(
        PlanQuestions.Id("O-😀"),
        PlanQuestions.Choice(PlanQuestions.Alternative.File, Some(PlanRelabels.Label("ę/part.md"))),
        Some(Diff3.Text("one\n\ntwo\n\n"))
      ),
      PlanQuestions.Answer(
        PlanQuestions.Id("S-a"),
        PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None),
        None
      )
    ),
    Some(PlanQuestions.Editions.Separate),
    Some(Id.of[Bundle](UUID(0L, 7L)))
  )

  private def fixture(twin: Twin)(work: World => Unit): Unit =
    val permit = Permit()
    twin match
      case Twin.Memory =>
        val memory = SharedMemory()
        work(World(Session.Service.InMemory(memory.cell(Map.empty), clock, permit), memory, permit))
      case Twin.Database =>
        TestDatabase.scratch("merge-session") { settings =>
          TestDatabase.opened(settings, Instance.Holder("merge-session")) { database =>
            val _ = value(database.migrate())
            work(
              World(
                Session.Service(database.transactor, PostgresSessionRepository(), clock, permit),
                database.transactor,
                permit
              )
            )
          }
        }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: absent sessions are empty and updates preserve complete resolutions"):
      fixture(twin) { world =>
        assertEquals(value(world.service.get(bundle)(using readGrant)), Session.empty(bundle))
        val saved = value(world.service.put(bundle, Session.Change(None, resolutions))(using writeGrant))
        assertEquals(saved.resolutions, resolutions)
        assertEquals(saved.updatedAt, Some(Bundle.Time.at(Instant.parse("2026-12-15T12:13:14.123456Z"))))
        assertEquals(value(world.service.get(bundle)(using readGrant)), saved)
        assertEquals(value(world.service.get(other)(using readGrant)), Session.empty(other))
      }

    test(s"${twin.toString}: a frozen clock still changes revisions and stale writers preserve the winner"):
      fixture(twin) { world =>
        val first = value(world.service.put(bundle, Session.Change(None, resolutions))(using writeGrant))
        val next = value(world.service.put(bundle, Session.Change(first.updatedAt, Resolution.empty))(using writeGrant))
        assert(next.updatedAt != first.updatedAt)
        assert(world.service.put(bundle, Session.Change(first.updatedAt, resolutions))(using writeGrant).isLeft)
        assert(world.service.put(bundle, Session.Change(None, resolutions))(using writeGrant).isLeft)
        assertEquals(value(world.service.get(bundle)(using readGrant)), next)
      }

    test(s"${twin.toString}: ambient owner writes are visible and an outer refusal rolls sessions back"):
      fixture(twin) { world =>
        val result = world.scope.atomically {
          for
            saved <- world.service.put(bundle, Session.Change(None, resolutions))(using writeGrant)
            read <- world.service.get(bundle)(using readGrant)
            _ = assertEquals(read, saved)
            rejected <- Left(refused)
          yield rejected
        }
        assertEquals(result, Left(refused))
        assertEquals(value(world.service.get(bundle)(using readGrant)), Session.empty(bundle))
      }

    test(s"${twin.toString}: maintenance admission refuses session writes without creating state"):
      fixture(twin) { world =>
        val held = value(world.permit.reserve(Permit.Operation.Restore))
        try assert(world.service.put(bundle, Session.Change(None, resolutions))(using writeGrant).isLeft)
        finally held.cancel()
        assertEquals(value(world.service.get(bundle)(using readGrant)), Session.empty(bundle))
      }

    test(s"${twin.toString}: a read-only ambient snapshot cannot be upgraded by a session write"):
      fixture(twin) { world =>
        val _ = intercept[IllegalStateException] {
          world.scope.readOnly(world.service.put(bundle, Session.Change(None, resolutions))(using writeGrant))
        }
        assertEquals(value(world.service.get(bundle)(using readGrant)), Session.empty(bundle))
      }
  }
