package com.histmersion
package api.library

import api.kernel.operation.{Catalogue, Command, Operation, Projection}

final class SourceFiles(largest: Projection.Note.Size) extends Catalogue[LibraryOperations]:
  def operations: Vector[Catalogue.Declared[LibraryOperations, ?, ?]] = LibraryOperations.operations
  def operation[I, O](declared: LibraryOperations[I, O]): Operation[I, O] = LibraryOperations.operation(declared)
  override def words[I, O](declared: LibraryOperations[I, O]): Vector[Command.Word] = LibraryOperations.words(declared)
  override def guidance[I, O](declared: LibraryOperations[I, O]): Option[Operation.Guidance] =
    LibraryOperations.guidance(declared)
  override def projection[I, O](declared: LibraryOperations[I, O]): Option[Projection] = declared match
    case LibraryOperations.ImportSource =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("file-or-dir")),
          switches = Vector(Command.Parameter.Name("force")),
          confirmation = None,
          job = None,
          files = Some(
            Projection.Files.Import(
              words(LibraryOperations.ImportSource),
              Projection.Note(
                kinds = Vector.empty,
                skip = Vector.empty,
                noun = Command.Parameter.Name("source"),
                input = Projection.Note.Input(
                  text = Command.Parameter.Name("text"),
                  slug = Command.Parameter.Name("citekey"),
                  kind = Command.Parameter.Name("kind"),
                  mtime = Command.Parameter.Name("mtime"),
                  force = Command.Parameter.Name("force"),
                  strict = Command.Parameter.Name("strict"),
                  local = Some(
                    Projection.Note.Local(
                      path = Command.Parameter.Name("md_path"),
                      identity = Command.Parameter.Name("citekey"),
                      body = Command.Parameter.Name("body"),
                      attachments = Command.Parameter.Name("figures"),
                      directory = Command.Segment.Text("figures"),
                      fallback = Command.Segment.Text("md"),
                      parents = Projection.Note.Count(3L),
                      maxBytes = largest
                    )
                  ),
                  omit = Vector(Command.Parameter.Name("kind"), Command.Parameter.Name("strict"))
                ),
                result = Projection.Note.Result(
                  imported = Command.Parameter.Name("imported"),
                  skipped = Command.Parameter.Name("skipped"),
                  failed = Command.Parameter.Name("failed"),
                  slug = Vector.empty
                )
              ),
              Projection.Mode.Directory,
              Vector.empty,
              None
            )
          )
        )
      )
    case LibraryOperations.ShowView | LibraryOperations.ShowSource | LibraryOperations.ShowPassages |
        LibraryOperations.ExportSource | LibraryOperations.Citekeys | LibraryOperations.Aliases |
        LibraryOperations.Neighbors | LibraryOperations.ShowGraph | LibraryOperations.ShowContradictions |
        LibraryOperations.PutSource | LibraryOperations.PatchSource | LibraryOperations.LintSource |
        LibraryOperations.FixSourceFormat | LibraryOperations.ResolveEdges | LibraryOperations.RenameSource |
        LibraryOperations.DeleteSource =>
      LibraryOperations.projection(declared)
