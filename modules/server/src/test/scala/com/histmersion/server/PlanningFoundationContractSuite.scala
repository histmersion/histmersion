package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, MergeHistory, MergeRule, PlanRelabels, StoredPlans}
import util.database.{DatabaseProblem, Instance, SharedMemory, SharedTransactor, TestDatabase}
import util.identity.{
  Alias,
  IdentityExchange,
  Origin,
  OriginService,
  PostgresIdentityExchange,
  PostgresOriginRepository,
  Record,
  Tombstone
}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

import scala.caps.SharedCapability

final class PlanningFoundationContractSuite extends FunSuite:
  private enum Twin:
    case Memory, Database

  private def clock: Clock = Clock.fixed(Instant.parse("2026-10-01T09:00:00Z"), ZoneOffset.UTC)
  private def uid(index: Long): Id[Record] = Id.of[Record](new UUID(0L, index))
  private def refused: Problems = NonEmptyVector.one(DatabaseProblem.Quiescing)
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private trait World extends SharedCapability:
    def origins: OriginService
    def identity: IdentityExchange
    def history: MergeHistory
    def shared: SharedTransactor

  private def fixture(twin: Twin)(work: World => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val origin = Origin(Id.of[Origin](new UUID(0L, 99L)), None, Record.Time.lift.carried(Bundle.Time.now(clock)))
      val here = OriginService.InMemory(memory.cell(Some(origin)))
      val identities = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
      val previous = MergeHistory.InMemory(memory.cell(MergeHistory.State.empty))
      work(new World:
        def origins: OriginService = here
        def identity: IdentityExchange = identities
        def history: MergeHistory = previous
        def shared: SharedTransactor = memory)
    case Twin.Database =>
      TestDatabase.scratch("planning-foundation") { settings =>
        TestDatabase.opened(settings, Instance.Holder("planning-foundation")) { database =>
          val _ = value(database.migrate())
          val here = OriginService(database.transactor, PostgresOriginRepository())
          val identities = IdentityExchange(database.transactor, PostgresIdentityExchange())
          val previous = MergeHistory(database.transactor, StoredPlans())
          work(new World:
            def origins: OriginService = here
            def identity: IdentityExchange = identities
            def history: MergeHistory = previous
            def shared: SharedTransactor = database.transactor)
        }
      }

  private def snapshot(world: World): MergeRule.Set.Base = value(
    MergeRule.Set.Foundation(world.origins, world.identity, world.history, world.shared).detached
  )

  Twin.values.foreach { twin =>
    val name = twin match
      case Twin.Memory   => "memory"
      case Twin.Database => "database"

    test(s"$name: the planning foundation reads public identity services and does not change any owner") {
      fixture(twin) { world =>
        given Creator = Creator.unrecorded
        val here = value(world.origins.here())
        val time = Record.Time.lift.carried(Bundle.Time.now(clock))
        val _ = value(world.identity.bury(Tombstone(uid(1L), Record.Kind("source"), here.id, time)))
        val _ =
          value(world.identity.redirect(Alias(retired = uid(2L), current = uid(3L), Record.Kind("source"), None, time)))
        val _ =
          value(world.identity.removeAlias(Alias.Removed(Alias.Name("zzformer1995_walls"), uid(3L), here.id, time)))
        val before = world.identity.snapshot(None)
        val first = snapshot(world)
        assertEquals(first.here, Bundle.Instance(here.id, here.label))
        assertEquals(first.aliases, Map(uid(2L) -> uid(3L)))
        assertEquals(first.tombstoned, Set(uid(1L)))
        assertEquals(
          first.removedAliases,
          Map(PlanRelabels.Label("zzformer1995_walls") -> Bundle.Time.lift.carried(time))
        )
        assertEquals(first.ledger, Map.empty)
        assertEquals(first.remembered, Map.empty)
        assertEquals(snapshot(world), first)
        assertEquals(world.history.snapshot, Right(MergeHistory.State.empty))
        assertEquals(world.identity.snapshot(None), before)
      }
    }

    test(s"$name: origin, identity and history share the ambient planning transaction") {
      fixture(twin) { world =>
        given Creator = Creator.unrecorded
        given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
        val before = value(world.origins.here())
        val identity = world.identity.snapshot(None)
        val answer = world.shared.atomically {
          for
            here <- world.origins.label(expected = before.label, label = Some(Origin.Label("staged")))
            _ <- world.identity.bury(
              Tombstone(uid(1L), Record.Kind("source"), here.id, Record.Time.lift.carried(Bundle.Time.now(clock)))
            )
            _ = assertEquals(snapshot(world).here.label, Some(Origin.Label("staged")))
            _ = assertEquals(snapshot(world).tombstoned, Set(uid(1L)))
            rejected <- Left(refused)
          yield rejected
        }
        assertEquals(answer, Left(refused))
        assertEquals(world.origins.here(), Right(before))
        assertEquals(world.identity.snapshot(None), identity)
        assertEquals(world.history.snapshot, Right(MergeHistory.State.empty))
      }
    }
  }
