package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.database.{Instance, Schema, SharedMemory, TestDatabase}
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

import scala.caps.SharedCapability

final class ImportHistoryContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory
  private enum Completion:
    case Commit, Rollback
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def grant: Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
  private def uid(value: Long): Id[Record] = Id.of[Record](UUID(0L, value))
  private def digest: Bundle.Digest = BundleEncoding.sha256(Vector.empty)
  private def site: Carried.Site =
    val sequence = AtomicLong(100L)
    val ids = new IdSource:
      def next[E](): Id[E] = Id.of[E](UUID(0L, sequence.incrementAndGet()))
    Carried.Site(Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC), ids, Id.of[Origin](UUID(0L, 1L)))
  private def plan: MergePlanner.Result =
    val manifest = Bundle.Manifest(
      Bundle.Format.current,
      Bundle.Version.current,
      Schema.Version("116"),
      Id.of[Bundle](UUID(0L, 8L)),
      Bundle.Instance(Id.of[Origin](UUID(0L, 2L)), None),
      since = None,
      asOf = None,
      Vector.empty,
      Bundle.Blobs(Bundle.Blobs.Count(0), Bundle.Bytes(0L)),
      Bundle.Reference(Bundle.Reference.Count(0), placesDigest = None, Bundle.Reference.Count(0), periodsDigest = None)
    )
    val empty = accepted(
      MergePlanner.decide(
        MergePlanner.Input(
          manifest,
          Bundle.Instance(Id.of[Origin](UUID(0L, 1L)), None),
          PlanRuns(Vector.empty),
          Map.empty,
          Map.empty,
          Set.empty,
          Set.empty,
          Map.empty,
          Map.empty,
          Vector.empty
        ),
        Vector.empty,
        None
      )
    )
    val line = BundlePlan.Line(
      Kind.Source,
      foreign = uid(20L),
      uid = uid(30L),
      PlanRelabels.Label("remote-source"),
      foreignRev = BundlePlan.Rev("foreign"),
      rev = BundlePlan.Rev("localized"),
      BundlePlan.Presence.Live,
      None,
      Vector.empty,
      Bundle.Payload("{}")
    )
    empty.modify(_.rows).setTo(Vector(BundlePlan.Row(line, None, BundlePlan.Decision.Insert)))

  private trait World extends SharedCapability:
    def record(plan: MergePlanner.Result, completion: Completion): Either[Problems, Option[Id[History.Merge]]]
    def rows: Either[Problems, Vector[History.Entry]]
    def planning: Either[Problems, MergeHistory.State]
    def reports: Either[Problems, Vector[Report]]

  private def fixture(twin: Twin)(work: (World^ -> Unit)^): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val history = memory.cell(History.State.empty)
      val previous = memory.cell(MergeHistory.State(Map.empty, Map.empty))
      val writes = ImportHistory.InMemory(history, previous, site)
      work(new World:
        def record(plan: MergePlanner.Result, completion: Completion): Either[Problems, Option[Id[History.Merge]]] =
          history.atomically {
            given WriteTx = new WriteTx {}
            writes
              .record(plan, digest, Report.Count(2), Creator.unrecorded)(using summon[WriteTx], grant)
              .flatMap(value => completed(value, completion))
          }
        def rows: Either[Problems, Vector[History.Entry]] = Right(history.get().entries)
        def planning: Either[Problems, MergeHistory.State] = Right(previous.get())
        def reports: Either[Problems, Vector[Report]] = Right(history.get().merges.map(_.report)))
    case Twin.Database =>
      TestDatabase.scratch("import-history") { settings =>
        TestDatabase.opened(settings, Instance.Holder("import-history")) { database =>
          val _ = accepted(database.migrate())
          val writes = StoredImportHistory(site)
          val repository = PostgresHistoryRepository()
          work(new World:
            def record(plan: MergePlanner.Result, completion: Completion): Either[Problems, Option[Id[History.Merge]]] =
              database.transactor.write {
                writes
                  .record(plan, digest, Report.Count(2), Creator.unrecorded)(using summon[WriteTx], grant)
                  .flatMap(value => completed(value, completion))
              }
            def rows: Either[Problems, Vector[History.Entry]] =
              database.transactor.read(repository.ledger(History.Filter.Recent, Bundle.PageSize(100)))
            def planning: Either[Problems, MergeHistory.State] = database.transactor.read(StoredPlans().snapshot)
            def reports: Either[Problems, Vector[Report]] = database.transactor.read {
              repository
                .list(Bundle.PageSize(100))
                .flatMap(_.foldLeft[Either[Problems, Vector[Report]]](Right(Vector.empty)) { (done, row) =>
                  for
                    values <- done
                    detail <- repository.detail(row.header.id)
                    found <- detail.toRight(NonEmptyVector.one(History.Refused.MissingDetail(row.header.id)))
                  yield values :+ found._1
                })
            })
        }
      }

  private def completed[A](value: A, completion: Completion): Either[Problems, A] = completion match
    case Completion.Commit   => Right(value)
    case Completion.Rollback => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))

  Twin.values.foreach { twin =>
    test(s"${twin.toString} records the foreign revision and localized UID once for an unchanged reimport") {
      fixture(twin) { world =>
        val selected = plan
        val merge = accepted(world.record(selected, Completion.Commit))
        assert(merge.nonEmpty)
        val rows = accepted(world.rows)
        assertEquals(rows.map(_.foreignUid), Vector(uid(20L)))
        assertEquals(rows.map(_.localUid), Vector(uid(30L)))
        assertEquals(rows.map(_.foreignRev), Vector(BundlePlan.Rev("foreign")))
        assertEquals(rows.map(_.localRevAfter), Vector(Some(BundlePlan.Rev("localized"))))
        assertEquals(accepted(world.planning).ledger(uid(20L)).local, uid(30L))
        assertEquals(
          accepted(world.reports).map(_.mode),
          Vector(Report.Mode.Imported(Report.Preview.Apply, Report.Count(2), Vector.empty, Some(selected.hash)))
        )
        val unchanged = selected.modify(_.rows).using(_.map(_.modify(_.decision).setTo(BundlePlan.Decision.Unchanged)))
        assertEquals(accepted(world.record(unchanged, Completion.Commit)), None)
        assertEquals(accepted(world.rows), rows)
        assertEquals(accepted(world.reports).size, 1)
      }
    }
    test(s"${twin.toString} rolls back the merge and ledger together") {
      fixture(twin) { world =>
        assert(world.record(plan, Completion.Rollback).isLeft)
        assertEquals(accepted(world.rows), Vector.empty)
        assertEquals(accepted(world.reports), Vector.empty)
        assertEquals(accepted(world.planning).ledger, Map.empty)
      }
    }
    test(s"${twin.toString} does not record ledger rows for its own instance") {
      fixture(twin) { world =>
        val own = plan.modify(_.manifest.instance).setTo(plan.here)
        assert(accepted(world.record(own, Completion.Commit)).nonEmpty)
        assertEquals(accepted(world.rows), Vector.empty)
        assertEquals(accepted(world.planning).ledger, Map.empty)
      }
    }
  }
