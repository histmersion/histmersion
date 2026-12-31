package com.histmersion
package api.jobs

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rendered,
  Requires,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.{path, query}

sealed trait JobsOperations[I, O]

object JobsOperations extends Catalogue[JobsOperations], Rendered[JobsOperations]:
  case object Page extends JobsOperations[JobPage.Asked, JobPage] with Requires[Permission.SettingsRead]
  case object Show extends JobsOperations[JobInfo.Id, JobInfo] with Requires[Permission.SettingsRead]
  case object Pause extends JobsOperations[JobInfo.Id, JobInfo] with Requires[Permission.SettingsWrite]
  case object Resume extends JobsOperations[JobInfo.Id, JobInfo] with Requires[Permission.SettingsWrite]
  case object Cancel extends JobsOperations[JobInfo.Id, JobInfo] with Requires[Permission.SettingsWrite]

  override def words[I, O](declared: JobsOperations[I, O]): Vector[Command.Word] = declared match
    case Page   => Vector(Command.Word("jobs"))
    case Show   => Vector(Command.Word("jobs"), Command.Word("show"))
    case Pause  => Vector(Command.Word("jobs"), Command.Word("pause"))
    case Resume => Vector(Command.Word("jobs"), Command.Word("resume"))
    case Cancel => Vector(Command.Word("jobs"), Command.Word("cancel"))

  override def guidance[I, O](declared: JobsOperations[I, O]): Option[Operation.Guidance] = declared match
    case Page =>
      Some(
        Operation.Guidance(
          "The background jobs, newest first (by when they were created, then by id): imports, OCR, backups, " +
            "merges and the rest; agent runs are not listed here. Filters: `kind` (one job kind, e.g. " +
            "ingest or events-import), `status` (queued, running, paused, done, failed or cancelled), `limit` " +
            "(default 50, at most 500), `before` (the cursor the previous page gave, for the next older page), " +
            "`since` and `until` (when it was created: a date, an ISO instant, or 7d / 12h / 30m ago; until " +
            "a date includes that whole day), `subject` (text in its detail, such as a citekey, or the start " +
            "of its id). " +
            "Use `job` for one job's progress and problems."
        )
      )
    case Show | Pause | Resume | Cancel => None

  def operations: Vector[Catalogue.Declared[JobsOperations, ?, ?]] =
    val page: Catalogue.Declared[JobsOperations, ?, ?] = declare(Page)
    val show: Catalogue.Declared[JobsOperations, ?, ?] = declare(Show)
    val pause: Catalogue.Declared[JobsOperations, ?, ?] = declare(Pause)
    val resume: Catalogue.Declared[JobsOperations, ?, ?] = declare(Resume)
    val cancel: Catalogue.Declared[JobsOperations, ?, ?] = declare(Cancel)
    Vector(page, show, pause, resume, cancel)

  override def markdown[I, O](declared: JobsOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Page   => listed(answer)
    case Show   => rendered(answer)
    case Pause  => rendered(answer)
    case Resume => rendered(answer)
    case Cancel => rendered(answer)

  private def rendered(answer: JobInfo): Markdown =
    val detail = answer.progress.fold("")(p => s" — ${p.shown}")
    val subject = JobInfo.Subject.of(answer).map(value => s"subject: ${value.shown}")
    Markdown.lines(Vector(s"job `${answer.id.shown}` (${answer.kind.shown}): ${answer.status.shown}$detail") ++ subject)

  private def listed(answer: JobPage): Markdown =
    val rows = answer.jobs.map { job =>
      val detail = job.progress.fold("")(p => s" — ${p.shown}")
      val subject = JobInfo.Subject.of(job).fold("")(value => s" · ${value.shown}")
      s"- `${job.id.shown}` ${job.kind.shown}: ${job.status.shown} · created ${job.createdAt.shown}$subject$detail"
    }
    val head = if rows.isEmpty then Vector("_No jobs._") else rows
    val more = answer.next.map(cursor => s"_older jobs: before=${cursor.shown}_").toVector
    val counted = Option
      .when(answer.kinds.nonEmpty)(
        answer.kinds.map(found => s"${found.kind.shown} ${found.count.shown}").mkString(" · ")
      )
      .toVector
    Markdown.lines(
      (if counted.isEmpty then Vector.empty else counted :+ "") ++ head ++ (if more.isEmpty then Vector.empty
                                                                            else "" +: more)
    )

  private def infoCodec: KindlingsJsonValueCodec[JobInfo] = summon[KindlingsJsonValueCodec[JobInfo]]
  private def infoShape: KindlingsSchema[JobInfo] = summon[KindlingsSchema[JobInfo]]

  private def asked: Input[JobPage.Asked] =
    Input
      .pair(
        Input.quadruple(
          Input.query(query[Option[JobInfo.Kind]]("kind").description("one job kind, e.g. ingest or events-import")),
          Input.query(
            query[Option[JobInfo.Status]]("status").description("queued, running, paused, done, failed or cancelled")
          ),
          Input.query(query[Option[JobPage.Limit]]("limit").description("jobs per page (default 50, at most 500)")),
          Input.query(
            query[Option[JobPage.Cursor]]("before").description("the next older page: the cursor the last page gave")
          )
        ),
        Input.triple(
          Input.query(
            query[Option[JobPage.Bound]]("since")
              .description("created at or after: 2026-10-01, an ISO instant, or 7d / 12h / 30m ago")
          ),
          Input.query(
            query[Option[JobPage.Bound]]("until")
              .description("created before the end of: 2026-10-01, or an ISO instant")
          ),
          Input.query(
            query[Option[JobPage.Subject]]("subject")
              .description("text in what it is about (citekey, source, detail), or the start of its id")
          )
        )
      )
      .map { case ((kind, status, limit, before), (since, until, subject)) =>
        JobPage.Asked(
          kind = kind,
          status = status,
          limit = limit,
          before = before,
          since = since,
          until = until,
          subject = subject
        )
      }(asked => ((asked.kind, asked.status, asked.limit, asked.before), (asked.since, asked.until, asked.subject)))

  def operation[I, O](declared: JobsOperations[I, O]): Operation[I, O] = declared match
    case Page =>
      Operation(
        id = Operation.Id("jobs"),
        summary =
          Operation.Summary("the background jobs, newest first, by kind, status, time and subject, a page at a time"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(asked.at("api", "jobs"), Output.body(Operation.json[JobPage]))
      )
    case Pause =>
      controlled(
        Operation.Id("job_pause"),
        "pause",
        Operation.Summary("request a cooperative pause of a stoppable background job")
      )
    case Resume =>
      controlled(
        Operation.Id("job_resume"),
        "resume",
        Operation.Summary("resume a background job paused by this server")
      )
    case Cancel =>
      controlled(Operation.Id("job_cancel"), "cancel", Operation.Summary("cancel a stoppable background job"))
    case Show =>
      Operation(
        id = Operation.Id("job"),
        summary = Operation.Summary("one background job: its kind, status, progress and problems"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.capture(path[JobInfo.Id]("id")).at("api", "jobs"),
          Output.body(Operation.json[JobInfo](using infoCodec, infoShape))
        )
      )

  private def controlled(id: Operation.Id, action: String, summary: Operation.Summary): Operation[JobInfo.Id, JobInfo] =
    Operation(
      id = id,
      summary = summary,
      surfaces = Surfaces.All,
      exchange = Exchange.post(
        Input.capture(path[JobInfo.Id]("id")).at("api", "jobs").followedBy(action),
        Output.body(Operation.json[JobInfo](using infoCodec, infoShape))
      )
    )
