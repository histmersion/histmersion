package com.histmersion
package api.media.assets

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
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.model.HeaderNames
import sttp.tapir.{byteBufferBody, header, path}

sealed trait AssetOperations[I, O]

object AssetOperations extends Catalogue[AssetOperations], Rendered[AssetOperations]:
  case object Figures extends AssetOperations[Asset.Source, Vector[Asset.Info]] with Requires[Permission.MediaRead]
  case object Detail extends AssetOperations[(Asset.Source, Asset.Name), Asset] with Requires[Permission.MediaRead]
  case object Upload
      extends AssetOperations[(Asset.Source, Vector[Asset.Input]), Asset.Stored]
      with Requires[Permission.MediaWrite]
  case object Patch
      extends AssetOperations[(Asset.Source, Asset.Name, Asset.Patch), Asset]
      with Requires[Permission.MediaWrite]
  case object File
      extends AssetOperations[(Asset.Source, Asset.Name), (Blob.Bytes, Asset.Mime)]
      with Requires[Permission.MediaRead]

  def operations: Vector[Catalogue.Declared[AssetOperations, ?, ?]] =
    val figures: Catalogue.Declared[AssetOperations, ?, ?] = declare(Figures)
    val detail: Catalogue.Declared[AssetOperations, ?, ?] = declare(Detail)
    val upload: Catalogue.Declared[AssetOperations, ?, ?] = declare(Upload)
    val patch: Catalogue.Declared[AssetOperations, ?, ?] = declare(Patch)
    val file: Catalogue.Declared[AssetOperations, ?, ?] = declare(File)
    Vector(figures, detail, upload, patch, file)

  override def words[I, O](declared: AssetOperations[I, O]): Vector[Command.Word] = declared match
    case Figures => Vector(Command.Word("assets"))
    case Detail  => Vector(Command.Word("asset"), Command.Word("show"))
    case Upload  => Vector(Command.Word("asset"), Command.Word("upload"))
    case Patch   => Vector(Command.Word("asset"), Command.Word("patch"))
    case File    => Vector(Command.Word("asset"), Command.Word("file"))

  def markdown[I, O](declared: AssetOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Figures => Asset.markdown(asked, answer)
    case Detail  => Asset.markdown(asked._1, answer)
    case Patch   => Asset.markdown(asked._1, answer)
    case Upload  => Markdown.lines(Vector(s"Stored ${answer.stored.shown} asset(s) for ${answer.citekey.shown}."))
    case File    => Markdown.lines(Vector("Binary source figure response."))

  private def rest(reason: Rationale): Surfaces = Surfaces.Only(NonEmptyVector.one(Surface.Rest), reason)

  private def source: Input[Asset.Source] =
    Input.capture(path[Asset.Source]("citekey")).at("api", "sources").followedBy("assets")
  private def named: Input[(Asset.Source, Asset.Name)] = Input.pair(source, Input.capture(path[Asset.Name]("name")))

  def operation[I, O](declared: AssetOperations[I, O]): Operation[I, O] = declared match
    case Figures =>
      Operation(
        id = Operation.Id("assets"),
        summary = Operation.Summary("list a source's figure files; an unknown source has no figures"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          source,
          Output.body(
            Operation.json[Vector[Asset.Info]](using
              summon[KindlingsJsonValueCodec[Vector[Asset.Info]]],
              summon[KindlingsSchema[Vector[Asset.Info]]]
            )
          )
        )
      )
    case Detail =>
      Operation(
        id = Operation.Id("get_asset"),
        summary = Operation.Summary("read a source figure's metadata and revision"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(named.followedBy("detail"), Output.body(Operation.json[Asset]))
      )
    case Upload =>
      Operation(
        id = Operation.Id("put_assets"),
        summary = Operation.Summary("add figures to an existing source as one batch"),
        surfaces = rest(Rationale("the legacy upload is an HTTP JSON body of base64 files")),
        exchange = Exchange.post(
          Input.pair(
            source,
            Input.body(
              Operation.json[Vector[Asset.Input]](using
                summon[KindlingsJsonValueCodec[Vector[Asset.Input]]],
                summon[KindlingsSchema[Vector[Asset.Input]]]
              )
            )
          ),
          Output.body(Operation.json[Asset.Stored])
        )
      )
    case Patch =>
      Operation(
        id = Operation.Id("patch_asset"),
        summary = Operation.Summary("update figure metadata at its current revision"),
        surfaces = Surfaces.All,
        exchange = Exchange.patch(
          Input.triple(source, Input.capture(path[Asset.Name]("name")), Input.body(Operation.json[Asset.Patch])),
          Output.body(Operation.json[Asset])
        )
      )
    case File =>
      Operation(
        id = Operation.Id("asset_file"),
        summary = Operation.Summary("download original source figure bytes"),
        surfaces = rest(Rationale("figure bytes travel as an HTTP binary response")),
        exchange = Exchange.get(
          Input.pair(
            Input.capture(path[Asset.Source]("citekey")).at("source").followedBy("assets"),
            Input.capture(path[Asset.Name]("name"))
          ),
          Output
            .pair(
              Output.binary(byteBufferBody.map(Blob.Bytes.received)(Blob.Bytes.sent)),
              Output.header(header[Asset.Mime](HeaderNames.ContentType))
            )
            .followedBy(Output.fixedHeader(header(HeaderNames.CacheControl, "public, max-age=31536000, immutable")))
        )
      )
