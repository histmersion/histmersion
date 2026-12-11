package com.histmersion.api.jobs

import com.histmersion.api.kernel.Markdown
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.api.kernel.operation.{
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
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.path

sealed trait JobsOperations[I, O]

object JobsOperations extends Catalogue[JobsOperations], Rendered[JobsOperations]:
  case object Show extends JobsOperations[JobInfo.Id, JobInfo] with Requires[Permission.InstanceRead]
  case object Pause extends JobsOperations[JobInfo.Id, JobInfo] with Requires[Permission.SettingsWrite]
  case object Resume extends JobsOperations[JobInfo.Id, JobInfo] with Requires[Permission.SettingsWrite]
  case object Cancel extends JobsOperations[JobInfo.Id, JobInfo] with Requires[Permission.SettingsWrite]

  override def words[I, O](declared: JobsOperations[I, O]): Vector[Command.Word] = declared match
    case Show   => Vector(Command.Word("jobs"), Command.Word("show"))
    case Pause  => Vector(Command.Word("jobs"), Command.Word("pause"))
    case Resume => Vector(Command.Word("jobs"), Command.Word("resume"))
    case Cancel => Vector(Command.Word("jobs"), Command.Word("cancel"))

  override def guidance[I, O](declared: JobsOperations[I, O]): Option[Operation.Guidance] = declared match
    case Show | Pause | Resume | Cancel => None

  def operations: Vector[Catalogue.Declared[JobsOperations, ?, ?]] =
    val show: Catalogue.Declared[JobsOperations, ?, ?] = declare(Show)
    val pause: Catalogue.Declared[JobsOperations, ?, ?] = declare(Pause)
    val resume: Catalogue.Declared[JobsOperations, ?, ?] = declare(Resume)
    val cancel: Catalogue.Declared[JobsOperations, ?, ?] = declare(Cancel)
    Vector(show, pause, resume, cancel)

  override def markdown[I, O](declared: JobsOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Show   => rendered(answer)
    case Pause  => rendered(answer)
    case Resume => rendered(answer)
    case Cancel => rendered(answer)

  private def rendered(answer: JobInfo): Markdown =
    val detail = answer.progress.fold("")(p => s" — ${p.shown}")
    val subject = JobInfo.Subject.of(answer).map(value => s"subject: ${value.shown}")
    Markdown.lines(Vector(s"job `${answer.id.shown}` (${answer.kind.shown}): ${answer.status.shown}$detail") ++ subject)

  private def infoCodec: KindlingsJsonValueCodec[JobInfo] = summon[KindlingsJsonValueCodec[JobInfo]]
  private def infoShape: KindlingsSchema[JobInfo] = summon[KindlingsSchema[JobInfo]]

  def operation[I, O](declared: JobsOperations[I, O]): Operation[I, O] = declared match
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
