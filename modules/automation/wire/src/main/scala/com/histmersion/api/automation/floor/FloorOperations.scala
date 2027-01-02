package com.histmersion
package api.automation.floor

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

sealed trait FloorOperations[I, O]

object FloorOperations extends Catalogue[FloorOperations], Rendered[FloorOperations]:
  case object ShowFloor extends FloorOperations[Unit, FloorView] with Requires[Permission.ResearchRead]

  def operations: Vector[Catalogue.Declared[FloorOperations, ?, ?]] =
    val shown: Catalogue.Declared[FloorOperations, ?, ?] = declare(ShowFloor)
    Vector(shown)

  override def words[I, O](declared: FloorOperations[I, O]): Vector[Command.Word] = declared match
    case ShowFloor => Vector(Command.Word("agent"), Command.Word("floor"))

  def markdown[I, O](declared: FloorOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ShowFloor => FloorView.markdown(answer)

  def operation[I, O](declared: FloorOperations[I, O]): Operation[I, O] = declared match
    case ShowFloor =>
      Operation(
        id = Operation.Id("floor"),
        summary = Operation.Summary(
          "the workflow floor: every kind of work (item kinds, decisions, the person's lists, the scheduler) with " +
            "its queue and what runs, and every line between them as working, scheduled, stopped with the reason " +
            "and who handles it, or idle"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "agents", "floor"), Output.body(Operation.json[FloorView]))
      )
