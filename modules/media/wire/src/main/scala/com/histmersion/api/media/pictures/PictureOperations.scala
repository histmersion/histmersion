package com.histmersion
package api.media.pictures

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
import api.kernel.time.Year
import api.media.assets.{Asset, Blob}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.model.HeaderNames
import sttp.tapir.{byteBufferBody, header, path, query, Codec, CodecFormat}

sealed trait PictureOperations[I, O]

object PictureOperations extends Catalogue[PictureOperations], Rendered[PictureOperations]:
  private given kinds: Codec[String, Asset.Kind, CodecFormat.TextPlain] = Operation.word(Asset.Kind.values.toVector)
  type Filters =
    (
        Option[Picture.Filter],
        Option[Picture.Filter],
        Option[Picture.Key],
        Option[Picture.Key],
        Option[Picture.Words],
        Option[Picture.Title]
    )
  type Page = (Option[Picture.Limit], Option[Picture.Offset])
  type Window = (Option[Asset.Kind], Option[Picture.Filter], Option[Picture.Filter], Option[Year], Option[Year])

  case object List extends PictureOperations[(Filters, Page), Picture.Page] with Requires[Permission.MediaRead]
  case object Show extends PictureOperations[Picture.Reference, Picture] with Requires[Permission.MediaRead]
  case object Facets extends PictureOperations[Unit, Picture.Facets] with Requires[Permission.MediaRead]
  case object Geo
      extends PictureOperations[(Window, Option[Picture.Limit]), Vector[Picture.Geo]]
      with Requires[Permission.MediaRead]
  case object File
      extends PictureOperations[Picture.Reference, (Blob.Bytes, Asset.Mime)]
      with Requires[Permission.MediaRead]
  case object Thumbnail
      extends PictureOperations[Picture.Reference, (Blob.Bytes, Asset.Mime)]
      with Requires[Permission.MediaRead]

  def operations: Vector[Catalogue.Declared[PictureOperations, ?, ?]] =
    val list: Catalogue.Declared[PictureOperations, ?, ?] = declare(List)
    val facets: Catalogue.Declared[PictureOperations, ?, ?] = declare(Facets)
    val geo: Catalogue.Declared[PictureOperations, ?, ?] = declare(Geo)
    val show: Catalogue.Declared[PictureOperations, ?, ?] = declare(Show)
    val file: Catalogue.Declared[PictureOperations, ?, ?] = declare(File)
    val thumbnail: Catalogue.Declared[PictureOperations, ?, ?] = declare(Thumbnail)
    Vector(list, facets, geo, show, file, thumbnail)

  override def words[I, O](declared: PictureOperations[I, O]): Vector[Command.Word] = declared match
    case List      => Vector(Command.Word("media"), Command.Word("list"))
    case Show      => Vector(Command.Word("media"), Command.Word("show"))
    case Facets    => Vector(Command.Word("media"), Command.Word("facets"))
    case Geo       => Vector(Command.Word("media"), Command.Word("geo"))
    case File      => Vector(Command.Word("media"), Command.Word("file"))
    case Thumbnail => Vector(Command.Word("media"), Command.Word("thumbnail"))

  def markdown[I, O](declared: PictureOperations[I, O], asked: I, answer: O): Markdown = declared match
    case List =>
      Markdown.lines(answer.items.map(item => s"- `${item.uid.shown}` — ${item.name.shown} (${item.mime.shown}, ${item.bytes.shown} bytes), license: ${item.license.fold("none")(_.shown)}${item.credit.fold("")(credit => s", ${credit.shown}")}"))
    case Show =>
      Markdown.lines(
        Vector(
          s"### ${answer.name.shown}",
          s"UID: ${answer.uid.shown}",
          s"Revision: ${answer.revision.shown}",
          s"${answer.mime.shown}, ${answer.bytes.shown} bytes",
          s"License: ${answer.license.fold("none")(_.shown)}"
        ) ++ answer.credit.map(credit => s"Credit: ${credit.shown}") ++ answer.author.map(author =>
          s"Author: ${author.shown}"
        ) ++ answer.licenseUrl.map(url => s"License URL: ${url.shown}") ++ answer.sourceUrl.map(url =>
          s"Source: ${url.shown}"
        ) ++ answer.originalUrl.map(url => s"Original: ${url.shown}") :+ answer.fileUrl.shown
      )
    case Facets =>
      Markdown.lines(
        answer.providers.map(row => s"- provider ${row.key.shown}: ${row.n.shown}") ++ answer.licences.map(row =>
          s"- license ${row.key.shown}: ${row.n.shown}"
        )
      )
    case Geo => Markdown.lines(answer.map(row => s"- ${row.assetName.shown}: ${row.lat.shown}, ${row.lon.shown}"))
    case File | Thumbnail => Markdown.lines(Vector("Binary picture response."))

  private def binary: Surfaces =
    Surfaces.Only(NonEmptyVector.one(Surface.Rest), Rationale("picture bytes travel as an HTTP binary response"))

  private def bytes: Output[(Blob.Bytes, Asset.Mime)] = Output
    .pair(
      Output.binary(byteBufferBody.map(Blob.Bytes.received)(Blob.Bytes.sent)),
      Output.header(header[Asset.Mime](HeaderNames.ContentType))
    )
    .followedBy(Output.fixedHeader(header(HeaderNames.CacheControl, "public, max-age=86400")))

  def operation[I, O](declared: PictureOperations[I, O]): Operation[I, O] = declared match
    case List =>
      Operation(
        id = Operation.Id("media"),
        summary = Operation.Summary("list stored pictures in retrieval order"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .pair(
              Input.sextuple(
                Input.query(query[Option[Picture.Filter]]("provider")),
                Input.query(query[Option[Picture.Filter]]("license")),
                Input.query(query[Option[Picture.Key]]("place")),
                Input.query(query[Option[Picture.Key]]("event")),
                Input.query(query[Option[Picture.Words]]("q")),
                Input.query(query[Option[Picture.Title]]("title"))
              ),
              Input.pair(
                Input.query(query[Option[Picture.Limit]]("limit")),
                Input.query(query[Option[Picture.Offset]]("offset"))
              )
            )
            .at("api", "media"),
          Output.body(Operation.json[Picture.Page])
        )
      )
    case Facets =>
      Operation(
        id = Operation.Id("media_facets"),
        summary = Operation.Summary("count stored picture providers and licenses"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "media", "facets"), Output.body(Operation.json[Picture.Facets]))
      )
    case Geo =>
      Operation(
        id = Operation.Id("media_geo"),
        summary = Operation.Summary("read located pictures in a signed-year window"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .pair(
              Input.quintuple(
                Input.query(query[Option[Asset.Kind]]("kind")),
                Input.query(query[Option[Picture.Filter]]("provider")),
                Input.query(query[Option[Picture.Filter]]("license")),
                Input.query(query[Option[Year]]("from")),
                Input.query(query[Option[Year]]("to"))
              ),
              Input.query(query[Option[Picture.Limit]]("limit"))
            )
            .at("api", "media-geo"),
          Output.body(
            Operation.json[Vector[Picture.Geo]](using
              summon[KindlingsJsonValueCodec[Vector[Picture.Geo]]],
              summon[KindlingsSchema[Vector[Picture.Geo]]]
            )
          )
        )
      )
    case Show =>
      Operation(
        id = Operation.Id("get_media"),
        summary = Operation.Summary("read one stored picture and its display targets"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.capture(path[Picture.Reference]("uid")).at("api", "media"),
          Output.body(Operation.json[Picture])
        )
      )
    case File =>
      Operation(
        id = Operation.Id("media_file"),
        summary = Operation.Summary("download original picture bytes"),
        surfaces = binary,
        exchange = Exchange.get(Input.capture(path[Picture.Reference]("uid")).at("media").followedBy("file"), bytes)
      )
    case Thumbnail =>
      Operation(
        id = Operation.Id("media_thumbnail"),
        summary = Operation.Summary("download a stored thumbnail or its figure fallback"),
        surfaces = binary,
        exchange = Exchange.get(Input.capture(path[Picture.Reference]("uid")).at("media").followedBy("thumb"), bytes)
      )
