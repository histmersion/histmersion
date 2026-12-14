package com.histmersion
package api.media.covers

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
import api.media.assets.{Asset, Blob}
import api.media.pictures.Picture
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import sttp.model.ContentTypeRange
import sttp.tapir.{byteBufferBody, path, query}

sealed trait CoverOperations[I, O]

object CoverOperations extends Catalogue[CoverOperations], Rendered[CoverOperations]:
  type Upload = (Asset.Source, Option[Picture.Provider], Picture.Key, Blob.Bytes)
  case object Put extends CoverOperations[Upload, Picture] with Requires[Permission.MediaWrite]

  def operations: Vector[Catalogue.Declared[CoverOperations, ?, ?]] = Vector(declare(Put))

  override def words[I, O](declared: CoverOperations[I, O]): Vector[Command.Word] =
    Vector(Command.Word("media"), Command.Word("put-cover"))

  def markdown[I, O](declared: CoverOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Put => Markdown.lines(Vector(s"Stored cover `${answer.name.shown}` (${answer.bytes.shown} bytes)."))

  def operation[I, O](declared: CoverOperations[I, O]): Operation[I, O] = declared match
    case Put =>
      Operation(
        Operation.Id("media_put_cover"),
        Operation.Summary("upload a local Calibre cover and select it for an existing source"),
        Surfaces
          .Only(NonEmptyVector.one(Surface.Rest), Rationale("the collection cover upload accepts an HTTP binary body")),
        Exchange.put(
          Input.quadruple(
            Input.capture(path[Asset.Source]("citekey")).at("api", "media", "sources").followedBy("cover"),
            Input.query(query[Option[Picture.Provider]]("provider")),
            Input.query(query[Picture.Key]("key")),
            Input.oneOfBody(
              ContentTypeRange.AnyRange -> Input.binary(byteBufferBody.map(Blob.Bytes.received)(Blob.Bytes.sent))
            )
          ),
          Output.body(Operation.json[Picture])
        )
      )
