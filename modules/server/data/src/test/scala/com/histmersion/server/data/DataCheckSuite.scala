package com.histmersion
package server.data

import api.data.checks.DataCheckReport
import domain.automation.approvals.ApprovalTables
import domain.automation.subjects.Approval
import server.ServerExit
import util.data.registry.Contribution
import util.database.{DatabaseProblem, DatabaseSettings, Schema, SpanCorrection, TableCensus}
import util.identity.stored.IdentityTables
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite

final class DataCheckSuite extends FunSuite:
  private val owner = Contribution.Owner("library")

  private def role(writable: Vector[Schema.Table], unreadable: Vector[Schema.Table]): TableCensus.Role =
    TableCensus.Role(
      DatabaseSettings.Login("reader"),
      superuser = false,
      creates = false,
      writable = writable,
      unreadable = unreadable
    )

  private def kinds(report: DataCheckReport): Vector[(DataCheckReport.Kind, Option[DataCheckReport.Name])] =
    report.problems.map(problem => problem.kind -> problem.table)

  private val pending: Vector[SpanCorrection.Pending] = SpanCorrection
    .verdict(SpanCorrection.Row.Span("[0,5)"))
    .map(verdict =>
      SpanCorrection.Pending(
        table = Schema.Table("places"),
        column = Schema.Column("period"),
        key = SpanCorrection.Row.Key("p1"),
        before = SpanCorrection.Row.Span("[0,5)"),
        verdict = verdict
      )
    )
    .toVector

  private val report = DataCheck.assembled(
    target = DataCheck.Label.of("jdbc:postgresql://127.0.0.1:55473/copy_test"),
    role = role(writable = Vector.empty, unreadable = Vector(Schema.Table("log_events"))),
    history = Vector.empty,
    counted = Vector(
      TableCensus.Counted(Schema.Table("sources"), TableCensus.Rows(3L)),
      TableCensus.Counted(Schema.Table("places"), TableCensus.Rows(0L))
    ),
    spans = pending,
    owned = Vector(
      DataCheck.Owned.Sources -> DataCheck.Outcome.Read(
        Vector(
          DataCheck.Read(
            Schema.Table("sources"),
            DataCheck.Tally.of(2L),
            Vector(DataCheck.Refusal(DataCheck.Label.of("UnknownStatus"), DataCheck.Tally.of(1L)))
          )
        )
      ),
      DataCheck.Owned.Jobs -> DataCheck.Outcome.Failed(
        NonEmptyVector.one(DatabaseProblem.MissingStatistics)
      ),
      DataCheck.Owned.Log -> DataCheck.Outcome.Skipped
    ),
    owners =
      Vector(owner -> Schema.Table("sources"), owner -> Schema.Table("log_events"), owner -> Schema.Table("gone"))
  )

  test("every stored table is listed once, in name order, with its owner, its rows and how it was read"):
    assertEquals(
      report.tables.map(table => (table.name, table.owner, table.rows, table.reader.ordinal)),
      Vector(
        (DataCheckReport.Name("log_events"), Some(DataCheckReport.Name("library")), None, 2),
        (DataCheckReport.Name("places"), None, Some(DataCheckReport.Count(0L)), 1),
        (DataCheckReport.Name("sources"), Some(DataCheckReport.Name("library")), Some(DataCheckReport.Count(3L)), 0)
      )
    )

  test("each problem names its table: unreadable, unowned, missing, an owner's failure, a refusal and a span"):
    assertEquals(
      kinds(report),
      Vector(
        DataCheckReport.Kind.Unreadable -> Some(DataCheckReport.Name("log_events")),
        DataCheckReport.Kind.Unowned -> Some(DataCheckReport.Name("places")),
        DataCheckReport.Kind.Missing -> Some(DataCheckReport.Name("gone")),
        DataCheckReport.Kind.Unreadable -> Some(DataCheckReport.Name("jobs")),
        DataCheckReport.Kind.Refused -> Some(DataCheckReport.Name("sources")),
        DataCheckReport.Kind.CorrectableSpan -> Some(DataCheckReport.Name("places"))
      )
    )
    val span = report.problems.last
    assertEquals(
      (span.column, span.key, span.before, span.after),
      (
        Some(DataCheckReport.Name("period")),
        Some(DataCheckReport.Text("p1")),
        Some(DataCheckReport.Text("[0,5)")),
        Some(DataCheckReport.Text("[1,5)"))
      )
    )
    assertEquals(report.problems(4).count, Some(DataCheckReport.Count(1L)))
    assertEquals(report.target, DataCheckReport.Text("jdbc:postgresql://127.0.0.1:55473/copy_test"))
    assertEquals(DataCheck.exit(report), ServerExit.Found)

  test("a database with nothing to say is clean and the command exits 0"):
    val clean = DataCheck.assembled(
      target = DataCheck.target("jdbc:postgresql://127.0.0.1:55473/copy_test?user=reader&password=secret"),
      role = role(writable = Vector.empty, unreadable = Vector.empty),
      history = Vector(Schema.Version("116")),
      counted = Vector(TableCensus.Counted(Schema.Table("sources"), TableCensus.Rows(3L))),
      spans = Vector.empty,
      owned = Vector(
        DataCheck.Owned.Sources -> DataCheck.Outcome.Read(
          Vector(DataCheck.Read(Schema.Table("sources"), DataCheck.Tally.of(3L), Vector.empty))
        )
      ),
      owners = Vector(owner -> Schema.Table("sources"))
    )
    assertEquals(clean.problems.size, 0)
    assertEquals(clean.verdict.ordinal, DataCheckReport.Verdict.Clean.ordinal)
    assertEquals(clean.schema, Vector(DataCheckReport.Name("116")))
    assertEquals(clean.target, DataCheckReport.Text("jdbc:postgresql://127.0.0.1:55473/copy_test"))
    assertEquals(DataCheck.exit(clean), ServerExit.Stopped)

  test("a role that can write is refused before any table is read"):
    val refused = DataCheck.refused(
      DataCheck.Label.of("copy"),
      role(writable = Vector(Schema.Table("sources")), unreadable = Vector.empty)
    )
    assertEquals(refused.tables.size, 0)
    assertEquals(kinds(refused), Vector(DataCheckReport.Kind.WritableRole -> None))
    assertEquals(refused.role.access.ordinal, DataCheckReport.Access.Writes.ordinal)
    assertEquals(DataCheck.exit(refused), ServerExit.Failed)

  test("the report is strict JSON that reads back to the same report"):
    val written = DataCheck.json(report)
    assertEquals(DataCheck.json(readFromString[DataCheckReport](written)), written)
    assert(written.contains("\"CorrectableSpan\""), written)

  test("an owner's report becomes the rows it read and its refusals by reason"):
    assertEquals(
      DataCheck
        .identity(IdentityTables.Report(origins = 1L, aliases = 2L, tombstones = 3L, removedAliases = 4L))
        .map(read => read.rows),
      Vector(DataCheck.Tally.of(1L), DataCheck.Tally.of(2L), DataCheck.Tally.of(3L), DataCheck.Tally.of(4L))
    )
    assertEquals(
      DataCheck.Owned.values.toVector.flatMap(_.tables).distinct.size,
      DataCheck.Owned.values.toVector.flatMap(_.tables).size
    )

  test("N1: the approvals are read through their row type, a proposal next refuses named by its kind"):
    assert(DataCheck.Owned.values.toVector.flatMap(_.tables).contains(Schema.Table("approvals")))
    assertEquals(
      DataCheck.approvals(
        ApprovalTables.Report(
          read = 7L,
          refused = Map(ApprovalTables.Refusal.Proposal(Approval.Kind("article-plan")) -> 85L)
        )
      ),
      Vector(
        DataCheck.Read(
          Schema.Table("approvals"),
          DataCheck.Tally.of(7L),
          Vector(DataCheck.Refusal(DataCheck.Label.of("proposal article-plan"), DataCheck.Tally.of(85L)))
        )
      )
    )
