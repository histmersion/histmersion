package com.histmersion
package api.data.storage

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

sealed trait StorageOperations[I, O]

object StorageOperations extends Catalogue[StorageOperations], Rendered[StorageOperations]:
  case object Read extends StorageOperations[Unit, StorageReport] with Requires[Permission.SettingsRead]

  def operations: Vector[Catalogue.Declared[StorageOperations, ?, ?]] =
    val read: Catalogue.Declared[StorageOperations, ?, ?] = declare(Read)
    Vector(read)

  override def words[I, O](declared: StorageOperations[I, O]): Vector[Command.Word] = declared match
    case Read => Vector(Command.Word("data"), Command.Word("storage"))

  override def guidance[I, O](declared: StorageOperations[I, O]): Option[Operation.Guidance] = declared match
    case Read => None

  def markdown[I, O](declared: StorageOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Read => StorageReport.markdown(answer)

  def operation[I, O](declared: StorageOperations[I, O]): Operation[I, O] = declared match
    case Read =>
      Operation(
        id = Operation.Id("data_storage"),
        summary = Operation.Summary("disk usage, volumes and cache details"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "data", "storage"), Output.body(Operation.json[StorageReport]))
      )
