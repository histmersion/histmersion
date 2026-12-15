package com.histmersion
package api.data.maintenance

import api.data.backup.Backup
import api.data.storage.StorageReport
import api.jobs.JobDetail
import api.jobs.JobInfo
import api.kernel.Markdown
import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.util.Locale

object Maintenance:
  type Rows = Rows.T
  object Rows extends Newtype[Long, Pure]
  type Version = Version.T
  object Version extends Newtype[String, Pure]
  type Force = Force.T
  object Force extends Newtype[Boolean, Pure]
  type Sources = Sources.T
  object Sources extends Newtype[Int, Pure]
  type Chunks = Chunks.T
  object Chunks extends Newtype[Int, Pure]
  type After = After.T
  object After extends Newtype[String, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
  type Table = Table.T
  object Table extends Newtype[String, Pure]
  type DeadRows = DeadRows.T
  object DeadRows extends Newtype[Long, Pure]

  @encodedName("RestoreRequest")
  final case class Restore(file: Backup.File, force: Option[Force]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("VacuumRequest")
  final case class Vacuum(analyze: Option[JobDetail.Vacuum.Analyze], tables: Option[Vector[JobDetail.Vacuum.Table]])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RestoreResult")
  final case class Restored(
      file: Backup.File,
      schemaVersion: Version,
      sourcesBefore: Rows,
      sourcesAfter: Rows,
      durationMs: Backup.Elapsed,
      warnings: Vector[Problem.Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ReindexResult")
  final case class Reindexed(sources: Sources, chunks: Chunks, lastCitekey: Option[After], remaining: Sources)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MaintenanceOperation")
  enum Operation derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("backup") case Backup
    @named("restore") case Restore
    @named("vacuum") case Vacuum
    @named("reindex") case Reindex
    @named("bundle") case Bundle

  @encodedName("MaintenanceStatus")
  final case class Status(active: Option[Operation]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Statistics(deadRows: DeadRows, bytes: StorageReport.Entry.Bytes)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Vacuumed(table: Table, before: Statistics, after: Statistics, durationMs: Backup.Elapsed)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  def restored(result: Restored): Markdown = Markdown.lines(
    Vector(
      "### Backup restored",
      "",
      s"- **file:** ${result.file.shown}",
      s"- **schema:** ${result.schemaVersion.shown}",
      s"- **sources:** ${result.sourcesBefore.shown} → ${result.sourcesAfter.shown}"
    ) ++ result.warnings.map(warning => s"- warning: ${warning.shown}")
  )

  def reindexed(result: Reindexed): Markdown = Markdown.lines(
    Vector(
      s"Reindexed ${result.sources.shown} source(s) into ${result.chunks.shown} chunks; ${result.remaining.shown} remain."
    ) ++
      result.lastCitekey.map(cursor => s"Continue with `histmersion reindex --after ${cursor.shown}`.")
  )

  def status(result: Status): Markdown = Markdown.lines(Vector(result.active match
    case None                    => "No maintenance operation is active."
    case Some(Operation.Backup)  => "A backup is active."
    case Some(Operation.Restore) => "A restore is active."
    case Some(Operation.Vacuum)  => "A vacuum is active."
    case Some(Operation.Reindex) => "A reindex is active."
    case Some(Operation.Bundle)  => "A bundle operation is active."))

  def job(result: JobInfo): Markdown =
    Markdown.lines(Vector(s"job `${result.id.shown}` (${result.kind.shown}): ${result.status.shown}"))

  def vacuumLine(result: Vacuumed): Markdown =
    val elapsed = String.format(Locale.ROOT, "%.1f s", Double.box(result.durationMs.period.toMillis.toDouble / 1000.0))
    Markdown.lines(
      Vector(
        s"${result.table.shown}: ${result.before.deadRows.shown} → ${result.after.deadRows.shown} dead rows, " +
          s"${result.before.bytes.human.shown} → ${result.after.bytes.human.shown} ($elapsed)"
      )
    )
