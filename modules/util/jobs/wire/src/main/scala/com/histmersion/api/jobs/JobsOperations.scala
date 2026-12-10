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

  override def words[I, O](declared: JobsOperations[I, O]): Vector[Command.Word] = declared match
    case Show => Vector(Command.Word("jobs"), Command.Word("show"))

  override def guidance[I, O](declared: JobsOperations[I, O]): Option[Operation.Guidance] = declared match
    case Show => None

  def operations: Vector[Catalogue.Declared[JobsOperations, ?, ?]] =
    val show: Catalogue.Declared[JobsOperations, ?, ?] = declare(Show)
    Vector(show)

  override def markdown[I, O](declared: JobsOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Show =>
      val detail = answer.progress.fold("")(p => s" — ${p.shown}")
      Markdown.lines(
        Vector(s"job `${answer.id.shown}` (${answer.kind.shown}): ${answer.status.shown}$detail")
      )

  private def infoCodec: KindlingsJsonValueCodec[JobInfo] = summon[KindlingsJsonValueCodec[JobInfo]]
  private def infoShape: KindlingsSchema[JobInfo] = summon[KindlingsSchema[JobInfo]]

  def operation[I, O](declared: JobsOperations[I, O]): Operation[I, O] = declared match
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
