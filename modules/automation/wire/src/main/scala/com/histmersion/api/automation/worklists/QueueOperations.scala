package com.histmersion
package api.automation.worklists

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import sttp.tapir.{path, stringBodyUtf8AnyFormat, Codec, CodecFormat, EndpointIO}

sealed trait QueueOperations[I, O]

object QueueOperations extends Catalogue[QueueOperations], Rendered[QueueOperations]:
  case object ExportQueue extends QueueOperations[QueueImported.List, Markdown] with Requires[Permission.ResearchRead]
  case object ImportQueue
      extends QueueOperations[(QueueImported.List, QueueImport), QueueImported]
      with Requires[Permission.ResearchWrite]

  def operations: Vector[Catalogue.Declared[QueueOperations, ?, ?]] =
    val exported: Catalogue.Declared[QueueOperations, ?, ?] = declare(ExportQueue)
    val imported: Catalogue.Declared[QueueOperations, ?, ?] = declare(ImportQueue)
    Vector(exported, imported)

  def markdown[I, O](declared: QueueOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ExportQueue => answer
    case ImportQueue => answer.markdown

  private def surfaces: Surfaces = Surfaces.Only(
    NonEmptyVector.one(Surface.Rest),
    Rationale(
      "the CLI reaches the queue files through export's meta folder, a whole directory as on master; " +
        "master exposes no MCP tool"
    )
  )

  private def text: EndpointIO.Body[String, Markdown] =
    stringBodyUtf8AnyFormat(summon[Codec[String, Markdown, CodecFormat.TextPlain]])

  private def list: Input[QueueImported.List] =
    Input.capture(path[QueueImported.List]("list").description("acquire, tasks or log"))

  def operation[I, O](declared: QueueOperations[I, O]): Operation[I, O] = declared match
    case ExportQueue =>
      Operation(
        id = Operation.Id("queue_export"),
        summary = Operation.Summary(
          "the work list rendered as its meta file (ACQUIRE.md, TASKS.md or LOG.md), its notes as the file's prose"
        ),
        surfaces = surfaces,
        exchange = Exchange.get(list.at("api", "queue").followedBy("export"), Output.body(text))
      )
    case ImportQueue =>
      Operation(
        id = Operation.Id("queue_import"),
        summary = Operation.Summary(
          "read a work list's meta file back: its items and prose blocks replace the list, or are added to it " +
            "when replace is false"
        ),
        surfaces = surfaces,
        exchange = Exchange.post(
          Input
            .pair(list, Input.body(Operation.json[QueueImport]))
            .at("api", "queue")
            .followedBy("import"),
          Output.body(Operation.json[QueueImported])
        )
      )
