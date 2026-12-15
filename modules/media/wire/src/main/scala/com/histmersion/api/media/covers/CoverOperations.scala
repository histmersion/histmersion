package com.histmersion
package api.media.covers

import api.jobs.JobInfo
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
  case object Run extends CoverOperations[MediaCovers.Request, MediaCovers.Report] with Requires[Permission.MediaWrite]
  case object Start extends CoverOperations[MediaCovers.Request, JobInfo] with Requires[Permission.MediaWrite]

  def operations: Vector[Catalogue.Declared[CoverOperations, ?, ?]] =
    val put: Catalogue.Declared[CoverOperations, ?, ?] = declare(Put)
    val run: Catalogue.Declared[CoverOperations, ?, ?] = declare(Run)
    val start: Catalogue.Declared[CoverOperations, ?, ?] = declare(Start)
    Vector(put, run, start)

  override def words[I, O](declared: CoverOperations[I, O]): Vector[Command.Word] = declared match
    case Put   => Vector(Command.Word("media"), Command.Word("put-cover"))
    case Run   => Vector(Command.Word("media"), Command.Word("covers"))
    case Start => Vector(Command.Word("media"), Command.Word("covers-job"))

  override def projection[I, O](declared: CoverOperations[I, O]): Option[Projection] = declared match
    case Put | Start => None
    case Run         =>
      Some(
        Projection(
          switches = Vector(
            Command.Parameter.Name("apply"),
            Command.Parameter.Name("dry-run"),
            Command.Parameter.Name("follow"),
            Command.Parameter.Name("refresh"),
            Command.Parameter.Name("covers"),
            Command.Parameter.Name("illustrations"),
            Command.Parameter.Name("calibre"),
            Command.Parameter.Name("open-library")
          ),
          fields = Vector(
            Projection.Field(
              Command.Parameter.Name("dry-run"),
              Vector(Command.Parameter.Name("dryRun")),
              Projection.Encoding.Json
            ),
            Projection.Field(
              Command.Parameter.Name("limit"),
              Vector(Command.Parameter.Name("limit")),
              Projection.Encoding.Json
            ),
            Projection.Field(
              Command.Parameter.Name("citekey"),
              Vector(Command.Parameter.Name("citekey")),
              Projection.Encoding.Trimmed
            ),
            Projection.Field(
              Command.Parameter.Name("refresh"),
              Vector(Command.Parameter.Name("refresh")),
              Projection.Encoding.Json
            ),
            Projection.Field(
              Command.Parameter.Name("covers"),
              Vector(Command.Parameter.Name("covers")),
              Projection.Encoding.Json
            ),
            Projection.Field(
              Command.Parameter.Name("illustrations"),
              Vector(Command.Parameter.Name("illustrations")),
              Projection.Encoding.Json
            ),
            Projection.Field(
              Command.Parameter.Name("isbn"),
              Vector(Command.Parameter.Name("isbn")),
              Projection.Encoding.Trimmed
            ),
            Projection.Field(
              Command.Parameter.Name("calibre"),
              Vector(Command.Parameter.Name("calibre")),
              Projection.Encoding.Json
            ),
            Projection.Field(
              Command.Parameter.Name("open-library"),
              Vector(Command.Parameter.Name("openLibrary")),
              Projection.Encoding.Json
            )
          ),
          confirmation = None,
          job = None,
          action = Some(
            Projection.Action(
              Command.Parameter.Name("apply"),
              Command.Parameter.Name("dryRun"),
              words(Start),
              Command.Parameter.Name("follow"),
              Projection.Action.Mode.Apply,
              Projection.Action.Following.Automatic,
              single = Vector(Command.Parameter.Name("citekey"))
            )
          )
        )
      )

  def markdown[I, O](declared: CoverOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Put   => Markdown.lines(Vector(s"Stored cover `${answer.name.shown}` (${answer.bytes.shown} bytes)."))
    case Run   => MediaCovers.markdown(answer)
    case Start => Markdown.lines(Vector(s"media covers job `${answer.id.shown}` started (`histmersion jobs` lists it)"))

  def operation[I, O](declared: CoverOperations[I, O]): Operation[I, O] = declared match
    case Run =>
      Operation(
        Operation.Id("media_covers"),
        Operation.Summary("preview source covers and illustrations or apply one source; bulk applies require a job"),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[MediaCovers.Request]).at("api", "media", "covers"),
          Output.body(Operation.json[MediaCovers.Report])
        )
      )
    case Start =>
      Operation(
        Operation.Id("media_covers_job"),
        Operation.Summary("start a source covers and illustrations job"),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[MediaCovers.Request]).at("api", "media", "covers", "job"),
          JobInfo.started
        )
      )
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
