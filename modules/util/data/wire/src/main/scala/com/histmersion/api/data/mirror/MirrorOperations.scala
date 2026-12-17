package com.histmersion
package api.data.mirror

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import sttp.tapir.{path, query, stringBodyUtf8AnyFormat, Codec, CodecFormat, EndpointIO}

sealed trait MirrorOperations[I, O]

object MirrorOperations extends Catalogue[MirrorOperations], Rendered[MirrorOperations]:
  case object Index extends MirrorOperations[List[Mirror.Record], Mirror] with Requires[Permission.SettingsRead]
  case object Note
      extends MirrorOperations[(Mirror.Name, Mirror.Record), Markdown]
      with Requires[Permission.SettingsRead]

  def operations: Vector[Catalogue.Declared[MirrorOperations, ?, ?]] =
    val index: Catalogue.Declared[MirrorOperations, ?, ?] = declare(Index)
    val note: Catalogue.Declared[MirrorOperations, ?, ?] = declare(Note)
    Vector(index, note)

  override def words[I, O](declared: MirrorOperations[I, O]): Vector[Command.Word] = declared match
    case Index => Vector(Command.Word("export"))
    case Note  => Vector(Command.Word("mirror"), Command.Word("note"))

  override def projection[I, O](declared: MirrorOperations[I, O]): Option[Projection] = declared match
    case Index =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("dir")),
          files = Some(
            Projection.Files.Mirror(
              words(Note),
              Vector(
                Projection.Section(
                  name = Command.Segment.Text("meta"),
                  directory = Command.Parameter.Name("meta-dir"),
                  skip = Command.Parameter.Name("no-meta")
                )
              )
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case Note => None

  def markdown[I, O](declared: MirrorOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Index => answer.markdown
    case Note  => answer

  private def surfaces: Surfaces = Surfaces.Only(
    NonEmptyVector.of(Surface.Rest, Surface.Cli),
    Rationale("the Markdown mirror is a folder the person keeps; master exposes no mirror MCP tool")
  )

  private def text: EndpointIO.Body[String, Markdown] =
    stringBodyUtf8AnyFormat(summon[Codec[String, Markdown, CodecFormat.TextPlain]])

  def operation[I, O](declared: MirrorOperations[I, O]): Operation[I, O] = declared match
    case Index =>
      Operation(
        id = Operation.Id("mirror_index"),
        summary = Operation.Summary(
          "every note file of the Markdown mirror with its owner and record, and the files of known old names " +
            "a full export removes; only restricts the files and prunes nothing"
        ),
        surfaces = surfaces,
        exchange = Exchange.get(
          Input
            .query(query[List[Mirror.Record]]("only").description("records to export; all when absent"))
            .at("api", "mirror"),
          Output.body(Operation.json[Mirror])
        )
      )
    case Note =>
      Operation(
        id = Operation.Id("mirror_note"),
        summary = Operation.Summary("one mirror file's Markdown note, rendered by the record's owner"),
        surfaces = surfaces,
        exchange = Exchange.get(
          Input
            .pair(Input.capture(path[Mirror.Name]("name")), Input.capture(path[Mirror.Record]("record")))
            .at("api", "mirror"),
          Output.body(text)
        )
      )
