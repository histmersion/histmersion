package com.histmersion
package api.data.diagnostics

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

sealed trait AboutOperations[I, O]

object AboutOperations extends Catalogue[AboutOperations], Rendered[AboutOperations]:
  case object Read extends AboutOperations[Unit, AboutView.About] with Requires[Permission.InstanceRead]

  def operations: Vector[Catalogue.Declared[AboutOperations, ?, ?]] =
    val read: Catalogue.Declared[AboutOperations, ?, ?] = declare(Read)
    Vector(read)

  override def words[I, O](declared: AboutOperations[I, O]): Vector[Command.Word] = declared match
    case Read => Vector(Command.Word("about"))

  override def guidance[I, O](declared: AboutOperations[I, O]): Option[Operation.Guidance] = declared match
    case Read => None

  def markdown[I, O](declared: AboutOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Read => AboutView.About.markdown(answer)

  def operation[I, O](declared: AboutOperations[I, O]): Operation[I, O] = declared match
    case Read =>
      Operation(
        id = Operation.Id("about"),
        summary = Operation.Summary(
          "the server's build, health, jobs, corpus counts, storage and configuration file, with what went wrong"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "about"), Output.body(Operation.json[AboutView.About]))
      )
