package com.histmersion
package api.library.notes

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
import api.library.{LibraryMarkdown, LibraryOperations}
import api.library.sources.Source
import util.nonempty.NonEmptyVector

sealed trait SeedOperations[I, O]

object SeedOperations extends Catalogue[SeedOperations], Rendered[SeedOperations]:
  case object SeedNotes extends SeedOperations[Seed, Source.Imported] with Requires[Permission.LibraryWrite]

  def operations: Vector[Catalogue.Declared[SeedOperations, ?, ?]] = Vector(declare(SeedNotes))

  override def words[I, O](declared: SeedOperations[I, O]): Vector[Command.Word] = declared match
    case SeedNotes => Vector(Command.Word("seed"))

  override def projection[I, O](declared: SeedOperations[I, O]): Option[Projection] = declared match
    case SeedNotes =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("dir")),
          argumentPresence = Command.Parameter.Presence.Optional,
          switches = Vector(Command.Parameter.Name("force")),
          files = Some(
            Projection.Files.Seed(
              sources = LibraryOperations.words(LibraryOperations.ImportSource),
              directory = Command.Segment.Text("sources"),
              resolve = LibraryOperations.words(LibraryOperations.ResolveEdges),
              articles = Vector(Command.Word("article"), Command.Word("import"))
            )
          ),
          confirmation = None,
          job = None
        )
      )

  def markdown[I, O](declared: SeedOperations[I, O], asked: I, answer: O): Markdown = declared match
    case SeedNotes => Markdown.lines(LibraryMarkdown.imported(answer))

  def operation[I, O](declared: SeedOperations[I, O]): Operation[I, O] = declared match
    case SeedNotes =>
      Operation(
        id = Operation.Id("seed_notes"),
        summary = Operation.Summary(
          "import every source note of a folder inside the server's corpus folder (the whole corpus when dir is " +
            "absent), with the figures beside each note; a note older than its stored source is skipped unless force"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("the corpus folder is a server-side tree the person keeps; master exposes no seed MCP tool")
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[Seed]).at("api", "seed"),
          Output.body(Operation.json[Source.Imported])
        )
      )
