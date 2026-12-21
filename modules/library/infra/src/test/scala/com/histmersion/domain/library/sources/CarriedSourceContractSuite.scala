package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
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
import java.util.concurrent.atomic.AtomicInteger

final class CarriedSourceContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory
  private enum Completion:
    case Commit, Rollback
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def refused: Problems = NonEmptyVector.one(Bundle.Refused.InvalidPage)

  private trait World:
    def sources: SourceService
    def recorded: Int
    def write(change: SourceExchange.Import, completion: Completion): Either[Problems, Unit]

  private def fixture(twin: Twin, purpose: String)(work: World => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val state = memory.cell(LibraryState.empty)
      val logging = Recording()
      val service = SourceService.InMemory(state, Samples.site, Source.Referrer.Holding(Vector(logging)))
      work(new World:
        def sources: SourceService = service
        def recorded: Int = logging.count
        def write(change: SourceExchange.Import, completion: Completion): Either[Problems, Unit] = state.atomically {
          given WriteTx = new WriteTx {}
          given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
          service.carried(change, Creator.unrecorded).flatMap(_ => completed(completion))
        })
    case Twin.Database =>
      TestDatabase.scratch(s"carried-sources-$purpose") { settings =>
        TestDatabase.opened(settings, Instance.Holder("carried-sources")) { database =>
          val _ = accepted(database.migrate())
          val logging = Recording()
          val service = SourceService(
            database.transactor,
            PostgresSourceRepository(),
            Samples.site,
            Source.Referrer.Registry(Vector(logging))
          )
          work(new World:
            def sources: SourceService = service
            def recorded: Int = logging.count
            def write(change: SourceExchange.Import, completion: Completion): Either[Problems, Unit] =
              database.transactor.write {
                given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
                service.carried(change, Creator.unrecorded).flatMap(_ => completed(completion))
              })
        }
      }

  final private class Recording extends Source.Referrer.Held:
    private val calls = AtomicInteger(0)
    def count: Int = calls.get()
    def saved: Source.Referrer.Saved =
      val before = calls.get()
      new Source.Referrer.Saved:
        def restore(): Unit = calls.set(before)
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] =
      val _ = (rename, shorts, creator)
      Right(Source.Referrer.Renamed.none)
    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] =
      val _ = (source, keys, shorts)
      Right(Deletion.Report.none)
    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      val _ = (source, keys)
      Right(())
    def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
      val _ = deletion
      val _ = calls.incrementAndGet()
      Right(Some(Deletion.LogEntry(1)))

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
    test(s"${twin.toString}: carried deletion leaves logging to the incoming records; manual deletion records it") {
      fixture(twin, "deletion") { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val imported = Citekey("zqcarried_removed")
        val _ = accepted(world.sources.put(imported, Put.scanned(imported, Body.Text("imported")), Creator.unrecorded))
        accepted(world.write(SourceExchange.Import.RemovedSource(imported), Completion.Commit))
        assert(world.sources.get(imported).isLeft)
        assertEquals(world.recorded, 0)
        val manual = Citekey("zqmanual_removed")
        val _ = accepted(world.sources.put(manual, Put.scanned(manual, Body.Text("manual")), Creator.unrecorded))
        val _ = accepted(world.sources.delete(manual, Deletion.Mode.Apply, Creator.unrecorded))
        assertEquals(world.recorded, 1)
      }
    }
    test(s"${twin.toString}: carried updates retain local creator and preserve foreign revision and provenance") {
      fixture(twin, "provenance") { world =>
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
      fixture(twin, "rollback") { world =>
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
