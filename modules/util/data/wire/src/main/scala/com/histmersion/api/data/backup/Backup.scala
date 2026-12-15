package com.histmersion
package api.data.backup

import api.data.storage.StorageReport
import api.kernel.Markdown
import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.{Duration, Instant}

object Backup:
  type File = File.T
  object File extends Newtype[String, Pure]
  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]
  type Digest = Digest.T
  object Digest extends Newtype[String, Pure]
  type Elapsed = Elapsed.T
  object Elapsed extends Newtype[Long, Pure]:
    extension (elapsed: Elapsed) def period: Duration = Duration.ofMillis(unwrap(elapsed))
  type Time = Time.T
  object Time extends Newtype[Instant, Pure]

  @encodedName("BackupState")
  enum State derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("running") case Running
    @named("done") case Done
    @named("failed") case Failed

  @encodedName("BackupInfo")
  final case class Info(file: File, bytes: Bytes, createdAt: Time)
      derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("BackupStatus")
  final case class Status(
      file: File,
      state: State,
      durationMs: Elapsed,
      bytes: Option[Bytes],
      sha256: Option[Digest],
      problems: Option[NonEmptyVector[Problem]],
      pruned: Vector[File]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  def listing(found: Vector[Info]): Markdown =
    if found.isEmpty then Markdown.lines(Vector("_No backups on the server yet._"))
    else
      Markdown.lines(
        Vector(s"### ${found.size.toString} backup(s)", "") ++ found.map { info =>
          val size = StorageReport.Entry.Bytes.lift.carried(info.bytes).human
          s"- **${info.file.shown}** — ${size.shown} · ${info.createdAt.shown}"
        }
      )

  def progress(status: Status): Markdown =
    status.state match
      case State.Running =>
        Markdown.lines(
          Vector(
            "### Backup running",
            "",
            s"- **file:** ${status.file.shown}",
            s"- **for:** ${status.durationMs.period.toSeconds.toString} s — " +
              "`histmersion backup` waits for it; `GET /api/backup/status` reports when it is written"
          )
        )
      case State.Failed =>
        val problems = status.problems.fold("unknown")(_.toVector.map(_.text.shown).mkString("; "))
        Markdown.lines(Vector("### Backup failed", "", s"- **file:** ${status.file.shown}", s"- **error:** $problems"))
      case State.Done =>
        val heading = Vector("### Backup written", "", s"- **file:** ${status.file.shown}")
        val details = (status.bytes, status.sha256) match
          case (Some(bytes), Some(digest)) =>
            Vector(
              s"- **size:** ${StorageReport.Entry.Bytes.lift.carried(bytes).human.shown}",
              s"- **sha256:** `${digest.shown}`",
              s"- **took:** ${status.durationMs.shown} ms"
            )
          case _ => Vector.empty
        val pruning = Option.when(details.nonEmpty && status.pruned.nonEmpty)(
          s"- **pruned** (older than the newest kept): ${status.pruned.map(_.shown).mkString(", ")}"
        )
        val warnings =
          status.problems.toVector.flatMap(_.toVector).map(problem => s"- **warning:** ${problem.text.shown}")
        Markdown.lines(heading ++ details ++ pruning ++ warnings)
