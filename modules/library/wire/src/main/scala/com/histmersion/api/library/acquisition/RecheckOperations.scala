package com.histmersion
package api.library.acquisition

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
import kernel.boundary.text.Show.shown

sealed trait RecheckOperations[I, O]

object RecheckOperations extends Catalogue[RecheckOperations], Rendered[RecheckOperations]:
  case object Run extends RecheckOperations[Rechecked.Asked, Rechecked] with Requires[Permission.LibraryWrite]

  override def words[I, O](declared: RecheckOperations[I, O]): Vector[Command.Word] = declared match
    case Run => Vector(Command.Word("acquire"), Command.Word("recheck"))

  def markdown[I, O](declared: RecheckOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Run =>
      Markdown.lines(
        Vector(
          s"${answer.open.shown} open · ${answer.due.shown} due · ${answer.closed.shown} closed · ${answer.fetched.shown} fetched · ${answer.noCopy.shown} no legal copy · ${answer.failed.shown} failed"
        ) ++
          answer.job.map(job => s"job ${job.id.shown}: ${job.status.shown}") ++
          answer.rows.map(row => s"- #${row.item.shown}: ${row.action.shown} — ${row.detail.shown}")
      )

  def operations: Vector[Catalogue.Declared[RecheckOperations, ?, ?]] = Vector(declare(Run))

  def operation[I, O](declared: RecheckOperations[I, O]): Operation[I, O] = declared match
    case Run =>
      Operation(
        id = Operation.Id("acquire_recheck"),
        summary =
          Operation.Summary("recheck acquisition items through the legal chain, or preview the pass without writing"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Rechecked.Asked]).at("api", "queue", "acquire", "recheck"),
          Output.body(Operation.json[Rechecked])
        )
      )
