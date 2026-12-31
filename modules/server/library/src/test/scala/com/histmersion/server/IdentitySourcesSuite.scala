package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.findings.Finding
import domain.library.sources.{Deletion, PostgresSourceRepository, Put, Samples, Source, SourceService}
import util.database.{Instance, SharedMemory, SharedTransactor, TestDatabase}
import util.identity.{
  Alias,
  IdentityExchange,
  Origin,
  OriginService,
  PostgresIdentityExchange,
  PostgresOriginRepository,
  Record
}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class IdentitySourcesSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  private def fixture[A](twin: Twin)(
      use: (SourceService, IdentityExchange, SharedTransactor, OriginService, AtomicReference[Instant]) => A
  ): A =
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val site = Samples.site.modify(_.clock).setTo(clock)
    twin match
      case Twin.Memory =>
        val shared = SharedMemory()
        val core = SourceService.InMemory(shared.cell(LibraryState.empty), site)
        val identity = IdentityExchange.InMemory(shared.cell(IdentityExchange.State.empty))
        val origins =
          OriginService.InMemory(Some(Origin(site.origin, None, Record.Time.lift.carried(Source.Time.of(clock)))))
        use(IdentitySources(core, identity, shared, origins, clock), identity, shared, origins, moment)
      case Twin.Postgres =>
        TestDatabase.scratch("m8_source_identity") { settings =>
          TestDatabase.opened(settings, Instance.Holder("source-identity")) { database =>
            val _ = value(database.migrate())
            val core =
              SourceService(database.transactor, PostgresSourceRepository(), site, Source.Referrer.Registry.none)
            val identity = IdentityExchange(database.transactor, PostgresIdentityExchange())
            val origins = OriginService(database.transactor, PostgresOriginRepository())
            use(
              IdentitySources(core, identity, database.transactor, origins, clock),
              identity,
              database.transactor,
              origins,
              moment
            )
          }
        }

  private def input: Put = Samples.bare
    .into[Put]
    .withFieldComputed(_.status, value => Some(value.status))
    .withFieldConst(_.body, None)
    .withFieldConst(
      _.findings,
      Vector(Finding.Input(Finding.Claim("the walls"), None, None, None, None, Vector.empty, None, None))
    )
    .withFieldConst(_.edges, Vector.empty)
    .transform

  Twin.values.foreach { twin =>
    test(s"${twin.label}: public owner ports retain alias deletion clocks and source/finding tombstones atomically") {
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
      fixture(twin) { (sources, identity, shared, origins, moment) =>
        val a = Citekey("clock2001_a")
        val b = Citekey("clock2001_b")
        val c = Citekey("clock2001_c")
        val source = value(sources.put(a, input, creator))
        val findings = value(sources.findings(a))
        val _ = moment.updateAndGet(_.plusSeconds(1L))
        val _ = value(sources.rename(citekey = a, to = b, creator))
        assertEquals(value(identity.snapshot(None)).removed, Vector.empty)
        val _ = moment.updateAndGet(_.plusSeconds(1L))
        val _ = value(sources.rename(citekey = b, to = a, creator))
        val removed = value(identity.snapshot(None)).removed
        assertEquals(removed.map(_.name), Vector(Alias.Name("clock2001_a")))
        assertEquals(removed.map(_.record), Vector(source.uid))
        assertEquals(removed.map(_.origin), Vector(value(origins.here()).id))
        assertEquals(value(identity.snapshot(removed.headOption.map(_.deleted))).removed, Vector.empty)
        val _ = moment.updateAndGet(_.plusSeconds(1L))
        val _ = value(sources.rename(citekey = a, to = b, creator))
        val checkpoint = value(identity.snapshot(None))
        assertEquals(checkpoint.removed.map(_.name), Vector(Alias.Name("clock2001_b")))
        val failure: Either[Problems, Unit] = Left(NonEmptyVector.one(Origin.Problem.Unset))
        assertEquals(
          shared.atomically {
            for
              _ <- sources.rename(citekey = b, to = c, creator)
              _ <- failure
            yield ()
          },
          failure
        )
        assertEquals(value(identity.snapshot(None)), checkpoint)
        assertEquals(value(sources.current(a)), Some(b))
        assertEquals(value(sources.current(c)), None)
        val _ = moment.updateAndGet(_.plusSeconds(1L))
        val _ = value(sources.delete(b, Deletion.Mode.Apply, creator))
        val tombstones = value(identity.snapshot(None)).tombstones
        assertEquals(tombstones.map(_.record).toSet, (findings.map(_.uid) :+ source.uid).toSet)
        assertEquals(tombstones.map(_.kind).toSet, Set(Record.Kind("source"), Record.Kind("finding")))
        assert(tombstones.forall(_.origin == source.origin))
        assertEquals(value(identity.snapshot(None)).removed, checkpoint.removed)
      }
    }
  }
