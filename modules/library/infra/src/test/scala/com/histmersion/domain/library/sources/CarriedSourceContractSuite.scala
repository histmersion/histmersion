package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.sources.exchange.SourceExchange
import util.data.exchange.Bundle
import util.database.{Instance, SharedMemory, TestDatabase}
import util.identity.Origin
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.UUID

final class CarriedSourceContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory
  private enum Completion:
    case Commit, Rollback
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def refused: Problems = NonEmptyVector.one(Bundle.Refused.InvalidPage)

  private trait World:
    def sources: SourceService
    def write(change: SourceExchange.Import, completion: Completion): Either[Problems, Unit]

  private def fixture(twin: Twin)(work: World => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val state = memory.cell(LibraryState.empty)
      val service = SourceService.InMemory(state, Samples.site)
      work(new World:
        def sources: SourceService = service
        def write(change: SourceExchange.Import, completion: Completion): Either[Problems, Unit] = state.atomically {
          given WriteTx = new WriteTx {}
          given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
          service.carried(change, Creator.unrecorded).flatMap(_ => completed(completion))
        })
    case Twin.Database =>
      TestDatabase.scratch("carried-sources") { settings =>
        TestDatabase.opened(settings, Instance.Holder("carried-sources")) { database =>
          val _ = accepted(database.migrate())
          val service = Samples.stored(database.transactor)
          work(new World:
            def sources: SourceService = service
            def write(change: SourceExchange.Import, completion: Completion): Either[Problems, Unit] =
              database.transactor.write {
                given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
                service.carried(change, Creator.unrecorded).flatMap(_ => completed(completion))
              })
        }
      }

  private def completed(completion: Completion): Either[Problems, Unit] = completion match
    case Completion.Commit   => Right(())
    case Completion.Rollback => Left(refused)

  private def foreign(source: Source): Source = source
    .modify(_.title)
    .setTo(Source.Title("Carried title"))
    .modify(_.origin)
    .setTo(Id.of[Origin](UUID(0L, 15L)))
    .modify(_.creator)
    .setTo(Creator.unrecorded)
    .modify(_.updated)
    .setTo(Source.Time.lift.carried(Samples.Moment.at("2026-12-15T10:00:00Z")))
    .modify(_.added)
    .setTo(Source.Added.lift.carried(Samples.Day.of("2026-11-01")))

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: carried updates retain local creator and preserve foreign revision and provenance") {
      fixture(twin) { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val key = Citekey("zqcarried_source")
        val before = accepted(world.sources.put(key, Put.scanned(key, Body.Text("before")), Samples.tell.creator))
        val incoming = foreign(before)
        accepted(
          world.write(
            SourceExchange.Import.Stored(incoming, Some(before.updated), Vector(Source.Isbn("9780140328721"))),
            Completion.Commit
          )
        )
        assertEquals(accepted(world.sources.get(key)), incoming.modify(_.creator).setTo(before.creator))
        assertEquals(world.sources.isbn(key), Right(Some(Source.Isbn("9780140328721"))))
        assertEquals(
          world.write(SourceExchange.Import.Stored(before, Some(before.updated), Vector.empty), Completion.Commit),
          Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
        )
        assertEquals(accepted(world.sources.get(key)).updated, incoming.updated)
      }
    }
    test(s"${twin.toString}: refused carried updates roll back provenance and identifier changes") {
      fixture(twin) { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val key = Citekey("zqcarried_rollback")
        val before = accepted(world.sources.put(key, Put.scanned(key, Body.Text("before")), Samples.tell.creator))
        assertEquals(
          world.write(
            SourceExchange.Import.Stored(foreign(before), Some(before.updated), Vector(Source.Isbn("9780140328721"))),
            Completion.Rollback
          ),
          Left(refused)
        )
        assertEquals(world.sources.get(key), Right(before))
        assertEquals(world.sources.isbn(key), Right(None))
      }
    }
  }
