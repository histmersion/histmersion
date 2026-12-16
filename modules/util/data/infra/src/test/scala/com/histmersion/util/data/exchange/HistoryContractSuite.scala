package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.data.stored.exchange.{ReportRow, ResolutionRow}
import util.database.{DatabaseProblem, Instance, Schema, SharedMemory, TestDatabase}
import util.database.Sql.written
import util.identity.{Alias, Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.Instant
import java.util.UUID

final class HistoryContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory

  private def grant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def id(value: Long): Id[History.Merge] = Id.of[History.Merge](UUID(0L, value))
  private def uid(value: Long): Id[Record] = Id.of[Record](UUID(0L, value))
  private def at: Bundle.Time = Bundle.Time.at(Instant.parse("2026-12-15T12:13:14Z"))
  private def digest: Bundle.Digest = Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
  private def from: Bundle.Instance = Bundle.Instance(Id.of[Origin](UUID(0L, 7L)), Some(Origin.Label("remote")))
  private def resolutions: Resolution = Resolution(
    Vector(
      PlanQuestions.Answer(
        PlanQuestions.Id("O-😀"),
        PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None),
        Some(Diff3.Text("one\n\ntwo\n"))
      )
    ),
    Some(PlanQuestions.Editions.Separate),
    None
  )
  private def report(parent: Long): ReportRow = ReportRow(
    Id.of[Bundle](UUID(0L, parent)),
    ReportRow.Instance(from.id, from.label),
    applied = true,
    counts = Vector.empty,
    problems = Vector.empty,
    notes = Vector(PlanQuestions.Text("preserved")),
    mergeId = None,
    issues = Some(Vector.empty),
    dryRun = Some(false),
    blobs = Some(Report.Count(0)),
    conflicts = Some(Vector.empty),
    planHash = None,
    backup = None,
    tally = None,
    reviews = None,
    logEntry = None,
    replanChanges = None
  )
  private def merge(parent: Long): History.Merge = History.Merge(
    History.Header(id(parent), Id.of[Bundle](UUID(0L, parent)), digest, from, at, None, None),
    accepted(report(parent).model),
    Some(resolutions)
  )
  private def entry(foreign: Long, local: Long, kind: Kind, parent: Long): History.Entry = History.Entry(
    foreignUid = uid(foreign),
    kind,
    id(parent),
    BundlePlan.Rev("foreign"),
    localUid = uid(local),
    Some(BundlePlan.Rev("local")),
    BundlePlan.Decision.FastForward,
    at
  )
  private def records: Vector[History.Entry] = Vector(
    entry(foreign = 3L, local = 8L, Kind.Source, parent = 2L),
    entry(foreign = 2L, local = 7L, Kind.Event, parent = 1L),
    entry(foreign = 1L, local = 7L, Kind.Source, parent = 1L)
  )
  private def decisions: Map[PlanQuestions.Id, History.Remembered] = Vector("𐀀", "é", "A", ".", "\ue000").map { issue =>
    PlanQuestions.Id.lift.carried(PlanQuestions.Text.read(issue)) ->
      History.Remembered(id(1L), PlanQuestions.Choice(PlanQuestions.Alternative.KeepLeft, None))
  }.toMap

  final private class Labels extends History.Labels:
    def target(reference: History.Reference): Either[Problems, Option[Id[Record]]] = Right(
      Option.when(reference == History.Reference("source-key"))(uid(7L))
    )
    def names(records: Set[History.Key]): Either[Problems, Map[History.Key, PlanRelabels.Label]] =
      Right(
        Map(
          History.Key(Kind.Source, uid(7L)) -> PlanRelabels.Label("current-key"),
          History.Key(Kind.Event, uid(7L)) -> PlanRelabels.Label("event-key")
        ).filter((key, _) => records(key))
      )
    def redirects(record: Id[Record]): Either[Problems, Vector[Alias]] = Right(
      Vector(
        Alias(
          retired = uid(3L),
          current = record,
          Record.Kind("source"),
          Some(Id.lift[Alias.Merge].carried(id(1L))),
          Record.Time.lift.carried(at)
        )
      )
    )
    def counts(merges: Set[Id[History.Merge]]): Either[Problems, Map[Id[History.Merge], Report.Count]] =
      Right(Option.when(merges(id(1L)))(id(1L) -> Report.Count(1)).toMap)

  private def fixture(twin: Twin)(work: History => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val state = accepted(History.State.of(Vector(merge(1L), merge(2L)), decisions, records))
      work(History.InMemory(memory.cell(state), Labels()))
    case Twin.Database =>
      TestDatabase.scratch("merge-history") { settings =>
        TestDatabase.opened(settings, Instance.Holder("merge-history")) { database =>
          val _ = accepted(database.migrate())
          val _ = accepted(database.transactor.write {
            Vector(1L, 2L).foreach { parent =>
              val row = merge(parent).header
              val json = ReportRow.Json.encoded(report(parent))
              val selected = ResolutionRow.Json.of(resolutions)
              val _ =
                sql"""INSERT INTO merges(id, bundle_id, bundle_sha256, from_instance, from_label, applied_at, report, resolutions)
                VALUES (${row.id}, ${row.bundleId}, ${row.bundleSha256}, ${row.from.id}, ${row.from.label}, ${row.appliedAt}, $json::jsonb, $selected::jsonb)""".update.written
            }
            records.foreach { row =>
              val decision = PlanQuestions.Text("FastForward")
              val _ =
                sql"""INSERT INTO merge_ledger(foreign_uid, kind, merge_id, foreign_rev, local_uid, local_rev_after, decision, recorded_at)
                VALUES (${row.foreignUid}, ${row.kind.record}, ${row.mergeId}, ${row.foreignRev}, ${row.localUid}, ${row.localRevAfter}, $decision, ${row.recordedAt})""".update.written
            }
            decisions.foreach { (issue, value) =>
              val _ =
                sql"INSERT INTO merge_decisions(issue_id, decision, merge_id) VALUES ($issue, ${value.choice.wire}, ${value.merge})".update.written
            }
            Right(())
          })
          work(History(database.transactor, PostgresHistoryRepository(), Labels()))
        }
      }

  test("damaged stored history identifies the report or resolution column without an empty fallback"):
    TestDatabase.scratch("merge-history-corrupt") { settings =>
      TestDatabase.opened(settings, Instance.Holder("merge-history-corrupt")) { database =>
        val _ = accepted(database.migrate())
        val row = merge(1L).header
        val json = ReportRow.Json.encoded(report(1L))
        val invalid = ResolutionRow.Json("{\"unexpected\":1}")
        val _ = accepted(database.transactor.write {
          val _ =
            sql"""INSERT INTO merges(id, bundle_id, bundle_sha256, from_instance, from_label, applied_at, report, resolutions)
            VALUES (${row.id}, ${row.bundleId}, ${row.bundleSha256}, ${row.from.id}, ${row.from.label}, ${row.appliedAt}, $json::jsonb, $invalid::jsonb)""".update.written
          Right(())
        })
        val service = History(database.transactor, PostgresHistoryRepository(), Labels())
        val prefix = Id.Prefix("00000000-0000-0000-0000-000000000001")
        assertEquals(
          service.show(prefix)(using grant),
          Left(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merges"), Schema.Column("resolutions"))))
        )
        val damaged = ReportRow.Json("{\"unexpected\":1}")
        val _ = accepted(database.transactor.write {
          val _ =
            sql"UPDATE merges SET report = $damaged::jsonb, resolutions = NULL WHERE id = ${row.id}".update.written
          Right(())
        })
        assertEquals(
          service.show(prefix)(using grant),
          Left(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merges"), Schema.Column("report"))))
        )
      }
    }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: history lists use descending UUID ties and include owned counts"):
      fixture(twin) { history =>
        val rows = accepted(history.list(Bundle.PageSize(2))(using grant))
        assertEquals(rows.map(_.header.id), Vector(id(2L), id(1L)))
        assertEquals(rows.map(_.ledgerRows), Vector(Report.Count(1), Report.Count(2)))
        assertEquals(rows.map(_.redirects), Vector(Report.Count(0), Report.Count(1)))
        assertEquals(accepted(history.list(Bundle.PageSize(1))(using grant)), rows.take(1))
      }
    test(s"${twin.toString}: prefix lookup retains reports, resolutions and code-point ordered remembered answers"):
      fixture(twin) { history =>
        val prefix = Id.Prefix("00000000-0000-0000-0000-000000000001")
        val detail = accepted(history.show(prefix)(using grant))
        assertEquals(detail.report, accepted(report(1L).model))
        assertEquals(detail.resolutions, Some(resolutions))
        assertEquals(
          detail.remembered.map(_.issue),
          Vector(
            PlanQuestions.Id("."),
            PlanQuestions.Id("A"),
            PlanQuestions.Id("é"),
            PlanQuestions.Id("\ue000"),
            PlanQuestions.Id("𐀀")
          )
        )
        assert(history.show(Id.Prefix("00000000"))(using grant).isLeft)
        assert(history.show(Id.Prefix("ffffffff"))(using grant).isLeft)
      }
    test(s"${twin.toString}: ledger selects recent, merge and UID alias rows before limiting and decorating"):
      fixture(twin) { history =>
        val recent = accepted(history.ledger(History.Query(None, None, Bundle.PageSize(3)))(using grant))
        assertEquals(recent.entries.map(_.entry.foreignUid), Vector(uid(1L), uid(2L), uid(3L)))
        assertEquals(
          recent.entries.map(_.label),
          Vector(Some(PlanRelabels.Label("current-key")), Some(PlanRelabels.Label("event-key")), None)
        )
        val selected = accepted(History.Query.Merge.of(History.Reference("00000000-0000-0000-0000-000000000001")))
        val grouped = accepted(history.ledger(History.Query(None, Some(selected), Bundle.PageSize(3)))(using grant))
        assertEquals(grouped.entries.map(_.entry.foreignUid), Vector(uid(2L), uid(1L)))
        val aliases = accepted(
          history.ledger(History.Query(Some(History.Reference("source-key")), Some(selected), Bundle.PageSize(3)))(using
            grant
          )
        )
        assertEquals(aliases.entries, recent.entries)
        assertEquals(aliases.query, Some(History.Reference("source-key")))
        assertEquals(aliases.redirects.map(_.retired), Vector(uid(3L)))
        val capped = accepted(history.ledger(History.Query(None, None, Bundle.PageSize(1)))(using grant))
        assertEquals(capped.entries, recent.entries.take(1))
      }
    test(s"${twin.toString}: lookup refusals validate a supplied merge even when a UID takes precedence"):
      fixture(twin) { history =>
        val missing = accepted(History.Query.Merge.of(History.Reference("ffffffff")))
        assert(
          history
            .ledger(History.Query(Some(History.Reference("source-key")), Some(missing), Bundle.PageSize(3)))(using
              grant
            )
            .isLeft
        )
        assert(
          history
            .ledger(History.Query(Some(History.Reference("absent-key")), None, Bundle.PageSize(3)))(using grant)
            .isLeft
        )
      }
  }
