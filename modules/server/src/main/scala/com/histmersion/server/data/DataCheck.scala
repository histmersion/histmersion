package com.histmersion
package server.data

import api.data.checks.DataCheckReport
import domain.automation.approvals.ApprovalTables
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import domain.library.findings.stored.FindingTables
import domain.library.sources.stored.SourceTables
import domain.personal.stored.PersonalTables
import kernel.Newtype
import kernel.boundary.text.Show.shown
import server.ServerExit
import util.data.registry.Contribution
import util.database.{Schema, SpanCorrection, Sql, TableCensus}
import util.identity.stored.IdentityTables
import util.jobs.stored.JobTable
import util.log.stored.LogTables

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure

final class DataCheck(transactor: Transactor, contributions: Vector[Contribution], fetch: Sql.FetchSize):
  def report(target: DataCheck.Label): Either[Problems, DataCheckReport] =
    transactor.read(TableCensus.role()).flatMap { role =>
      if !role.selectOnly then Right(DataCheck.refused(target, role))
      else
        for
          counted <- transactor.read(TableCensus.counted())
          history <-
            if role.unreadable.contains(DataCheck.history) then Right(Vector.empty)
            else transactor.read(TableCensus.history())
          spans <- transactor.read(SpanCorrection.pending())
        yield DataCheck.assembled(
          target = target,
          role = role,
          history = history,
          counted = counted,
          spans = spans,
          owned = DataCheck.Owned.values.toVector.map(owned => owned -> read(owned, role)),
          owners = contributions.flatMap(contribution => contribution.tables.map(contribution.owner -> _.name))
        )
    }

  private def read(owned: DataCheck.Owned, role: TableCensus.Role): DataCheck.Outcome =
    if owned.tables.exists(role.unreadable.contains) then DataCheck.Outcome.Skipped
    else
      val found = owned match
        case DataCheck.Owned.Jobs      => transactor.read(JobTable().check(fetch)).map(DataCheck.jobs)
        case DataCheck.Owned.Personal  => transactor.read(PersonalTables().check(fetch)).map(DataCheck.personal)
        case DataCheck.Owned.Identity  => transactor.read(IdentityTables().check(fetch)).map(DataCheck.identity)
        case DataCheck.Owned.Log       => transactor.read(LogTables().check(fetch)).map(DataCheck.log)
        case DataCheck.Owned.Findings  => transactor.read(FindingTables().check(fetch)).map(DataCheck.findings)
        case DataCheck.Owned.Sources   => transactor.read(SourceTables().check(fetch)).map(DataCheck.sources)
        case DataCheck.Owned.Approvals =>
          transactor.read(ApprovalTables().check(fetch)).map(DataCheck.approvals)
      found.fold(DataCheck.Outcome.Failed(_), DataCheck.Outcome.Read(_))

object DataCheck:
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    def of(text: String): Label = carry(text)

  type Tally = Tally.T
  object Tally extends Newtype[Long, Pure]:
    def of(count: Long): Tally = carry(count)

  def fetch: Sql.FetchSize = Sql.FetchSize(1000)

  def history: Schema.Table = Schema.Table("flyway_schema_history")

  enum Owned derives CanEqual:
    case Jobs, Personal, Identity, Log, Findings, Sources, Approvals

    def tables: Vector[Schema.Table] = this match
      case Jobs     => Vector(Schema.Table("jobs"))
      case Personal => Vector(Schema.Table("bookmarks"), Schema.Table("notes"), Schema.Table("read_marks"))
      case Identity =>
        Vector(
          Schema.Table("instance"),
          Schema.Table("uid_aliases"),
          Schema.Table("tombstones"),
          Schema.Table("alias_tombstones")
        )
      case Log       => Vector(Schema.Table("log_events"), Schema.Table("log_writes"), Schema.Table("log_counts"))
      case Findings  => Vector(Schema.Table("findings"))
      case Sources   => Vector(Schema.Table("sources"))
      case Approvals => Vector(Schema.Table("approvals"))

  final case class Refusal(label: Label, count: Tally) derives CanEqual

  final case class Read(table: Schema.Table, rows: Tally, refused: Vector[Refusal]) derives CanEqual

  enum Outcome derives CanEqual:
    case Read(tables: Vector[DataCheck.Read])
    case Failed(problems: Problems)
    case Skipped

  def jobs(report: JobTable.Report): Vector[Read] =
    Vector(
      Read(
        Schema.Table("jobs"),
        Tally.of(report.read + report.runs),
        report.refused.toVector.map((refusal, count) =>
          Refusal(Label.of(s"${refusal.kind.toString} ${refusal.status}"), Tally.of(count))
        ) ++ report.unreadable.toVector.map((unread, count) =>
          Refusal(Label.of(s"${unread.kind.toString} ${unread.column.toString}"), Tally.of(count))
        )
      )
    )

  def personal(report: PersonalTables.Report): Vector[Read] =
    Vector(
      Schema.Table("bookmarks") -> report.bookmarks,
      Schema.Table("notes") -> report.notes,
      Schema.Table("read_marks") -> report.readMarks
    ).map((table, count) => Read(table, Tally.of(count.read + count.removed), count.malformed.toVector.map(labelled)))

  def identity(report: IdentityTables.Report): Vector[Read] =
    Vector(
      Read(Schema.Table("instance"), Tally.of(report.origins), Vector.empty),
      Read(Schema.Table("uid_aliases"), Tally.of(report.aliases), Vector.empty),
      Read(Schema.Table("tombstones"), Tally.of(report.tombstones), Vector.empty),
      Read(Schema.Table("alias_tombstones"), Tally.of(report.removedAliases), Vector.empty)
    )

  def log(report: LogTables.Report): Vector[Read] =
    Vector(
      Read(
        Schema.Table("log_events"),
        Tally.of(report.events.read),
        report.events.unreadable.toVector.map((unread, count) =>
          Refusal(Label.of(s"${unread.kind} ${unread.column.toString}"), Tally.of(count))
        )
      ),
      Read(Schema.Table("log_writes"), Tally.of(report.writes.read), unreadableRows(report.writes)),
      Read(Schema.Table("log_counts"), Tally.of(report.counts.read), unreadableRows(report.counts))
    )

  def findings(report: FindingTables.Report): Vector[Read] =
    Vector(
      Read(
        Schema.Table("findings"),
        Tally.of(report.findings.read),
        report.findings.malformed.toVector.map(labelled)
      )
    )

  def approvals(report: ApprovalTables.Report): Vector[Read] =
    Vector(
      Read(
        Schema.Table("approvals"),
        Tally.of(report.read),
        report.refused.toVector.map {
          case (ApprovalTables.Refusal.Row, count)            => Refusal(Label.of("row"), Tally.of(count))
          case (ApprovalTables.Refusal.Proposal(kind), count) =>
            Refusal(Label.of(s"proposal ${kind.shown}"), Tally.of(count))
        }
      )
    )

  def sources(report: SourceTables.Report): Vector[Read] =
    Vector(
      Read(Schema.Table("sources"), Tally.of(report.sources.read), report.sources.malformed.toVector.map(labelled))
    )

  private def unreadableRows(rows: LogTables.Rows): Vector[Refusal] =
    if rows.unreadable == 0L then Vector.empty
    else Vector(Refusal(Label.of("unreadable"), Tally.of(rows.unreadable)))

  private def labelled[K](entry: (K, Long)): Refusal = Refusal(Label.of(entry._1.toString), Tally.of(entry._2))

  def target(url: String): Label = Label.of(url.takeWhile(_ != '?'))

  def refused(target: Label, role: TableCensus.Role): DataCheckReport =
    DataCheckReport(
      target = DataCheckReport.Text.lift.carried(target),
      role = wired(role),
      schema = Vector.empty,
      tables = Vector.empty,
      problems = Vector(
        problem(
          DataCheckReport.Kind.WritableRole,
          detail = Some(
            Label.of(
              s"the data check reads only on a role that can SELECT and nothing else; this one can write " +
                s"${role.writable.size.toString} tables or holds a role attribute that writes"
            )
          )
        )
      ),
      verdict = DataCheckReport.Verdict.Problems
    )

  def assembled(
      target: Label,
      role: TableCensus.Role,
      history: Vector[Schema.Version],
      counted: Vector[TableCensus.Counted],
      spans: Vector[SpanCorrection.Pending],
      owned: Vector[(Owned, Outcome)],
      owners: Vector[(Contribution.Owner, Schema.Table)]
  ): DataCheckReport =
    val rows = counted.map(found => found.table -> found.rows).toMap
    val present = (counted.map(_.table) ++ role.unreadable).distinct.sortBy(table => named(table).toString)
    val ownerOf = owners.map((owner, table) => table -> owner).toMap
    val reads = owned.flatMap {
      case (_, Outcome.Read(tables)) => tables
      case _                         => Vector.empty
    }
    val read = reads.map(_.table).toSet
    val tables = present.map { table =>
      DataCheckReport.Table(
        name = named(table),
        owner = ownerOf.get(table).map(owner => DataCheckReport.Name.lift.carried(owner)),
        rows = rows.get(table).map(found => DataCheckReport.Count.lift.carried(found)),
        reader =
          if role.unreadable.contains(table) then DataCheckReport.Reader.Unread
          else if read.contains(table) then DataCheckReport.Reader.RowType
          else DataCheckReport.Reader.CountOnly
      )
    }
    val unreadable = role.unreadable.map(table =>
      problem(
        DataCheckReport.Kind.Unreadable,
        table = Some(table),
        detail = Some(Label.of("the role cannot SELECT this table"))
      )
    )
    val unowned = present
      .filterNot(ownerOf.contains)
      .map(table =>
        problem(DataCheckReport.Kind.Unowned, table = Some(table), detail = Some(Label.of("no owner registers it")))
      )
    val missing = owners
      .map(_._2)
      .distinct
      .filterNot(present.contains)
      .map(table =>
        problem(DataCheckReport.Kind.Missing, table = Some(table), detail = Some(Label.of("registered, not stored")))
      )
    val failed = owned.flatMap {
      case (owner, Outcome.Failed(problems)) =>
        owner.tables.map(table =>
          problem(DataCheckReport.Kind.Unreadable, table = Some(table), detail = Some(Label.of(problems.toString)))
        )
      case _ => Vector.empty
    }
    val refusals = reads.flatMap(found =>
      found.refused.map(refusal =>
        problem(
          DataCheckReport.Kind.Refused,
          table = Some(found.table),
          count = Some(DataCheckReport.Count.lift.carried(refusal.count)),
          detail = Some(refusal.label)
        )
      )
    )
    val corrections = spans.map(span =>
      val after = span.verdict match
        case SpanCorrection.Verdict.Correctable(fixed) => Some(DataCheckReport.Text.lift.carried(fixed))
        case SpanCorrection.Verdict.Uncorrectable      => None
      DataCheckReport.Problem(
        kind =
          if after.isDefined then DataCheckReport.Kind.CorrectableSpan else DataCheckReport.Kind.UncorrectableSpan,
        table = Some(named(span.table)),
        column = Some(DataCheckReport.Name.lift.carried(span.column)),
        key = Some(DataCheckReport.Text.lift.carried(span.key)),
        before = Some(DataCheckReport.Text.lift.carried(span.before)),
        after = after,
        count = None,
        detail = None
      )
    )
    val problems = unreadable ++ unowned ++ missing ++ failed ++ refusals ++ corrections
    DataCheckReport(
      target = DataCheckReport.Text.lift.carried(target),
      role = wired(role),
      schema = history.map(version => DataCheckReport.Name.lift.carried(version)),
      tables = tables,
      problems = problems,
      verdict = if problems.isEmpty then DataCheckReport.Verdict.Clean else DataCheckReport.Verdict.Problems
    )

  def exit(report: DataCheckReport): ServerExit =
    (report.role.access, report.verdict) match
      case (DataCheckReport.Access.Writes, _)                                    => ServerExit.Failed
      case (DataCheckReport.Access.SelectOnly, DataCheckReport.Verdict.Clean)    => ServerExit.Stopped
      case (DataCheckReport.Access.SelectOnly, DataCheckReport.Verdict.Problems) => ServerExit.Found

  def summary(report: DataCheckReport): String =
    s"${report.tables.size.toString} tables, ${report.problems.size.toString} problems, ${report.verdict.toString}"

  def json(report: DataCheckReport): String = writeToString(report)

  private def wired(role: TableCensus.Role): DataCheckReport.Role =
    DataCheckReport.Role(
      login = DataCheckReport.Name.lift.carried(role.login),
      access = if role.selectOnly then DataCheckReport.Access.SelectOnly else DataCheckReport.Access.Writes,
      writable = role.writable.map(named)
    )

  private def named(table: Schema.Table): DataCheckReport.Name = DataCheckReport.Name.lift.carried(table)

  private def problem(
      kind: DataCheckReport.Kind,
      table: Option[Schema.Table] = None,
      count: Option[DataCheckReport.Count] = None,
      detail: Option[Label]
  ): DataCheckReport.Problem =
    DataCheckReport.Problem(
      kind = kind,
      table = table.map(named),
      column = None,
      key = None,
      before = None,
      after = None,
      count = count,
      detail = detail.map(label => DataCheckReport.Text.lift.carried(label))
    )
