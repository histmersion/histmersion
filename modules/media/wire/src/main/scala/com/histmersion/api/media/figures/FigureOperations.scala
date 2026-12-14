package com.histmersion
package api.media.figures

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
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

import sttp.tapir.query

sealed trait FigureOperations[I, O]

object FigureOperations extends Catalogue[FigureOperations], Rendered[FigureOperations]:
  case object FillLicences
      extends FigureOperations[Option[FigureLicenceFill.Apply], FigureLicenceFill]
      with Requires[Permission.MediaWrite]

  def operations: Vector[Catalogue.Declared[FigureOperations, ?, ?]] = Vector(declare(FillLicences))

  override def words[I, O](declared: FigureOperations[I, O]): Vector[Command.Word] =
    Vector(Command.Word("media"), Command.Word("fill-licences"))

  def markdown[I, O](declared: FigureOperations[I, O], asked: I, answer: O): Markdown = declared match
    case FillLicences => FigureLicenceFill.markdown(answer)

  def operation[I, O](declared: FigureOperations[I, O]): Operation[I, O] = declared match
    case FillLicences =>
      Operation(
        Operation.Id("media_fill_licences"),
        Operation.Summary(
          "fill blank source figure licences from nonblank source rights; preview unless apply is true"
        ),
        Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("Preserve the existing HTTP and CLI licence-fill operation")
        ),
        Exchange.post(
          Input.query(query[Option[FigureLicenceFill.Apply]]("apply")).at("api", "media", "fill-licences"),
          Output.body(Operation.json[FigureLicenceFill])
        )
      )
