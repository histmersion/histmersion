package com.histmersion
package api.media.assets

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
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import sttp.model.HeaderNames
import sttp.tapir.{byteBufferBody, header, path}

sealed trait IiifOperations[I, O]

object IiifOperations extends Catalogue[IiifOperations], Rendered[IiifOperations]:
  type ImageInput = ((Asset.Source, Asset.Name), ((Iiif.Text, Iiif.Text), (Iiif.Text, Iiif.Text)))
  case object Info extends IiifOperations[(Asset.Source, Asset.Name), Iiif.Info] with Requires[Permission.MediaRead]
  case object Image extends IiifOperations[ImageInput, (Blob.Bytes, Asset.Mime)] with Requires[Permission.MediaRead]

  def operations: Vector[Catalogue.Declared[IiifOperations, ?, ?]] =
    val info: Catalogue.Declared[IiifOperations, ?, ?] = declare(Info)
    val image: Catalogue.Declared[IiifOperations, ?, ?] = declare(Image)
    Vector(info, image)

  def markdown[I, O](operation: IiifOperations[I, O], input: I, answer: O): Markdown = operation match
    case Info =>
      Markdown.lines(
        Vector(s"IIIF image ${input._1.shown}/${input._2.shown}: ${answer.width.shown} × ${answer.height.shown}.")
      )
    case Image =>
      Markdown.lines(Vector(s"IIIF rendition ${input._1._1.shown}/${input._1._2.shown} (${answer._2.shown})."))

  private def named: Input[(Asset.Source, Asset.Name)] = Input.pair(
    Input.capture(path[Asset.Source]("citekey")).at("iiif"),
    Input.capture(path[Asset.Name]("name"))
  )

  def operation[I, O](declared: IiifOperations[I, O]): Operation[I, O] = declared match
    case Info =>
      Operation(
        id = Operation.Id("iiif_info"),
        summary = Operation.Summary("read IIIF Image API 3 information for a source figure"),
        surfaces = Surfaces.Only(NonEmptyVector.one(Surface.Rest), Rationale("IIIF is an HTTP image protocol")),
        exchange = Exchange.get(
          named.followedBy("info.json"),
          Output
            .body(Operation.json[Iiif.Info])
            .followedBy(Output.fixedHeader(header(HeaderNames.AccessControlAllowOrigin, "*")))
        )
      )
    case Image =>
      Operation(
        id = Operation.Id("iiif_image"),
        summary = Operation.Summary("crop and resize a source figure through IIIF"),
        surfaces =
          Surfaces.Only(NonEmptyVector.one(Surface.Rest), Rationale("IIIF renditions travel as HTTP binary responses")),
        exchange = Exchange.get(
          Input.pair(
            named,
            Input.pair(
              Input.pair(Input.capture(path[Iiif.Text]("region")), Input.capture(path[Iiif.Text]("size"))),
              Input.pair(Input.capture(path[Iiif.Text]("rotation")), Input.capture(path[Iiif.Text]("filename")))
            )
          ),
          Output
            .pair(
              Output.binary(byteBufferBody.map(Blob.Bytes.received)(Blob.Bytes.sent)),
              Output.header(header[Asset.Mime](HeaderNames.ContentType))
            )
            .followedBy(Output.fixedHeader(header(HeaderNames.CacheControl, "public, max-age=31536000, immutable")))
            .followedBy(Output.fixedHeader(header(HeaderNames.AccessControlAllowOrigin, "*")))
        )
      )
