package com.histmersion
package api.data.credits

import com.histmersion.api.kernel.Markdown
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

sealed trait CreditOperations[I, O]

object CreditOperations extends Catalogue[CreditOperations], Rendered[CreditOperations]:
  case object List extends CreditOperations[Unit, Credits] with Requires[Permission.InstanceRead]

  def operations: Vector[Catalogue.Declared[CreditOperations, ?, ?]] =
    val list: Catalogue.Declared[CreditOperations, ?, ?] = declare(List)
    Vector(list)

  override def words[I, O](declared: CreditOperations[I, O]): Vector[Command.Word] = declared match
    case List => Vector(Command.Word("data"), Command.Word("credits"))

  override def guidance[I, O](declared: CreditOperations[I, O]): Option[Operation.Guidance] = declared match
    case List => None

  def markdown[I, O](declared: CreditOperations[I, O], asked: I, answer: O): Markdown = declared match
    case List => Credit.markdown(answer.values)

  def operation[I, O](declared: CreditOperations[I, O]): Operation[I, O] = declared match
    case List =>
      Operation(
        id = Operation.Id("data_credits"),
        summary = Operation.Summary("dataset sources, uses, licences and attribution"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.empty.at("api", "data", "credits"),
          Output.body(Operation.json[Credits])
        )
      )
