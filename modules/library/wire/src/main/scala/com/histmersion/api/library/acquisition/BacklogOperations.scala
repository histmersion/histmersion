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

sealed trait BacklogOperations[I, O]

object BacklogOperations extends Catalogue[BacklogOperations], Rendered[BacklogOperations]:
  case object RepairAcquire
      extends BacklogOperations[BacklogRepaired.Asked, BacklogRepaired]
      with Requires[Permission.LibraryWrite]

  override def words[I, O](declared: BacklogOperations[I, O]): Vector[Command.Word] = declared match
    case RepairAcquire => Vector(Command.Word("agent"), Command.Word("autopilot"), Command.Word("repair-acquire"))

  def markdown[I, O](declared: BacklogOperations[I, O], asked: I, answer: O): Markdown = declared match
    case RepairAcquire => BacklogRepaired.markdown(answer)

  def operations: Vector[Catalogue.Declared[BacklogOperations, ?, ?]] = Vector(declare(RepairAcquire))

  def operation[I, O](declared: BacklogOperations[I, O]): Operation[I, O] = declared match
    case RepairAcquire =>
      Operation(
        id = Operation.Id("repair_acquire"),
        summary = Operation.Summary(
          "move the open acquisition items a watcher's sweep created for legal open-access works into that " +
            "watcher's ingest backlog, remove the ones the corpus holds meanwhile, keep the rest (a person's, a " +
            "plan's and a currency check's items are never touched); dryRun lists what it would do"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[BacklogRepaired.Asked]).at("api", "agents", "autopilot", "repair-acquire"),
          Output.body(Operation.json[BacklogRepaired])
        )
      )
