package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge}
import config.settings.Layers
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.exchange.{MergeControllers, PostgresSessionRepository, Session, YamlResolution}
import util.data.maintenance.Permit
import util.database.{DatabaseProblem, Instance, SharedMemory, SharedTransactor, TestDatabase}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import scala.caps.SharedCapability

final class MergeSessionContractSuite extends FunSuite:
  private enum Twin:
    case Memory, Database

  final private class World(val controllers: MergeControllers^, val scope: SharedTransactor, val permit: Permit)
      extends SharedCapability

  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def writeGrant: Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
  private def digest: WireBundle.Digest =
    WireBundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def selected: WireMerge.Resolution = WireMerge.Resolution(
    Vector(
      WireMerge.Answer(WireMerge.Issue.Id("O-one"), WireMerge.Text("file:ę/part.md"), Some(WireMerge.Text("ę😀\n\n")))
    ),
    WireMerge.Policy(Some(WireMerge.Editions.Separate)),
    None
  )

  private def controllers(service: Session.Service)(work: (MergeControllers^ -> Unit)^): Unit =
    val layers = Layers
      .of(TestDataDefaults.bundled, Layers.UserFile.none, Map.empty)
      .fold(error => fail(error.toString), identity)
    val defaults = TestDataDefaults.bundles(layers.resolved, TestDataDefaults.backups)
    work(
      MergeControllers(
        defaults.service,
        defaults.planning.service,
        service,
        YamlResolution(),
        defaults.planning.settings,
        ResearchAnswers()
      )
    )

  private def fixture(twin: Twin)(work: World => Unit): Unit =
    val permit = Permit()
    twin match
      case Twin.Memory =>
        val memory = SharedMemory()
        val service = Session.Service.InMemory(memory.cell(Map.empty), TestDataDefaults.clock, permit)
        controllers(service)(controller => work(World(controller, memory, permit)))
      case Twin.Database =>
        TestDatabase.scratch("merge-session-surface") { settings =>
          TestDatabase.opened(settings, Instance.Holder("merge-session-surface")) { database =>
            val _ = accepted(database.migrate())
            val service =
              Session.Service(database.transactor, PostgresSessionRepository(), TestDataDefaults.clock, permit)
            controllers(service)(controller => work(World(controller, database.transactor, permit)))
          }
        }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: the session boundary preserves complete selections and checks revisions"):
      fixture(twin) { world =>
        val empty = accepted(world.controllers.session(digest)(using readGrant))
        assertEquals(empty.updatedAt, None)
        assertEquals(empty.resolutions.resolve, Vector.empty)
        val first = accepted(world.controllers.put(digest, WireMerge.Session.Change(None, selected))(using writeGrant))
        assertEquals(first.resolutions, selected)
        assert(first.updatedAt.nonEmpty)
        val second =
          accepted(world.controllers.put(digest, WireMerge.Session.Change(first.updatedAt, selected))(using writeGrant))
        assert(second.updatedAt != first.updatedAt)
        assert(
          world.controllers.put(digest, WireMerge.Session.Change(first.updatedAt, selected))(using writeGrant).isLeft
        )
        assertEquals(accepted(world.controllers.session(digest)(using readGrant)), second)
      }

    test(s"${twin.toString}: malformed digests and every invalid answer are refused without state changes"):
      fixture(twin) { world =>
        val before = accepted(world.controllers.session(digest)(using readGrant))
        assert(world.controllers.session(WireBundle.Digest("broken"))(using readGrant).isLeft)
        assert(
          world.controllers
            .put(WireBundle.Digest("broken"), WireMerge.Session.Change(None, selected))(using writeGrant)
            .isLeft
        )
        val invalid = WireMerge.Resolution(
          Vector(
            WireMerge.Answer(WireMerge.Issue.Id("S-one"), WireMerge.Text("unknown"), None),
            WireMerge.Answer(WireMerge.Issue.Id("O-two"), WireMerge.Text("file"), None)
          ),
          WireMerge.Policy(None),
          None
        )
        val refused = world.controllers.put(digest, WireMerge.Session.Change(None, invalid))(using writeGrant)
        assertEquals(refused.swap.toOption.map(_.length), Some(2))
        assertEquals(accepted(world.controllers.session(digest)(using readGrant)), before)
      }

    test(s"${twin.toString}: session boundaries join outer transactions and roll back with their owners"):
      fixture(twin) { world =>
        val refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)
        val result = world.scope.atomically {
          for
            saved <- world.controllers.put(digest, WireMerge.Session.Change(None, selected))(using writeGrant)
            found <- world.controllers.session(digest)(using readGrant)
            _ = assertEquals(found, saved)
            rejected <- Left(refused)
          yield rejected
        }
        assertEquals(result, Left(refused))
        assertEquals(accepted(world.controllers.session(digest)(using readGrant)).updatedAt, None)
      }

    test(s"${twin.toString}: maintenance refuses session writes and leaves reads available"):
      fixture(twin) { world =>
        val before = accepted(world.controllers.session(digest)(using readGrant))
        val held = accepted(world.permit.reserve(Permit.Operation.Restore))
        try assert(world.controllers.put(digest, WireMerge.Session.Change(None, selected))(using writeGrant).isLeft)
        finally held.cancel()
        assertEquals(accepted(world.controllers.session(digest)(using readGrant)), before)
      }

    test(s"${twin.toString}: YAML parsing is read-only and retains named input errors"):
      fixture(twin) { world =>
        val before = accepted(world.controllers.session(digest)(using readGrant))
        val parsed = accepted(
          world.controllers.parse(WireMerge.Resolution.Text("resolve: {S-one: keep-right}\n"))(using readGrant)
        )
        assertEquals(parsed.resolve.map(_.decision), Vector(WireMerge.Text("keep-right")))
        assert(world.controllers.parse(WireMerge.Resolution.Text("resolve: ["))(using readGrant).isLeft)
        assert(world.controllers.parse(WireMerge.Resolution.Text("misspelled: null"))(using readGrant).isLeft)
        assertEquals(accepted(world.controllers.session(digest)(using readGrant)), before)
      }
  }
