package com.histmersion
package api.basemap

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
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.model.{HeaderNames, StatusCode}
import sttp.tapir.{byteBufferBody, header, path, query}

import java.nio.ByteBuffer
import java.util.Locale

sealed trait BasemapOperations[I, O]

object BasemapOperations extends Catalogue[BasemapOperations], Rendered[BasemapOperations]:
  case object Status extends BasemapOperations[Unit, Basemap.Status] with Requires[Permission.InstanceRead]
  case object Fetch extends BasemapOperations[Basemap.FetchQuery, JobInfo] with Requires[Permission.SettingsWrite]
  case object Remove
      extends BasemapOperations[Basemap.RemoveQuery, Basemap.Removed]
      with Requires[Permission.SettingsWrite]
  case object Tile
      extends BasemapOperations[
        (
            Basemap.LayerWire,
            Basemap.Zoom,
            Basemap.Tile.Column,
            Basemap.Tile.Row,
            Option[Basemap.Tile.Layers],
            Option[Basemap.Tile.Keys],
            Option[Basemap.Tile.Version]
        ),
        (
            ByteBuffer,
            Basemap.Tile.ContentType,
            Option[Basemap.Tile.ContentEncoding],
            Basemap.Tile.CacheControl,
            StatusCode
        )
      ]
      with Requires[Permission.InstanceRead]

  override def words[I, O](declared: BasemapOperations[I, O]): Vector[Command.Word] = declared match
    case Status => Vector(Command.Word("basemap"), Command.Word("status"))
    case Fetch  => Vector(Command.Word("basemap"), Command.Word("fetch"))
    case Remove => Vector(Command.Word("basemap"), Command.Word("rm"))
    case Tile   => Vector(Command.Word("basemap"), Command.Word("tile"))

  override def guidance[I, O](declared: BasemapOperations[I, O]): Option[Operation.Guidance] = None

  private def restAndCli: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("the basemap's status, fetch and remove are served over REST and the CLI; the tile is REST only")
    )

  private def restOnly: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest),
      Rationale("a tile is binary: only REST serves it")
    )

  def operations: Vector[Catalogue.Declared[BasemapOperations, ?, ?]] =
    val status: Catalogue.Declared[BasemapOperations, ?, ?] = declare(Status)
    val fetch: Catalogue.Declared[BasemapOperations, ?, ?] = declare(Fetch)
    val remove: Catalogue.Declared[BasemapOperations, ?, ?] = declare(Remove)
    val tile: Catalogue.Declared[BasemapOperations, ?, ?] = declare(Tile)
    Vector(status, fetch, remove, tile)

  override def markdown[I, O](declared: BasemapOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Status =>
      Markdown.lines(
        answer.layers.map(info =>
          s"${info.layer.shown} — ${info.present.toString.toLowerCase(Locale.ROOT)}, " +
            s"${info.tiles.fold("no tiles")(t => s"${t.shown} tiles")}" +
            info.version.fold("")(v => s", version ${v.shown}")
        ) :+ s"available: ${answer.available.toString.toLowerCase(Locale.ROOT)}; run `${answer.fetchCommand.shown}` to download"
      )
    case Fetch =>
      Markdown.lines(
        Vector(
          s"job `${answer.id.shown}` (${answer.kind.shown}) ${answer.status.shown}" +
            answer.progress.fold("")(p => s" — ${p.shown}")
        )
      )
    case Remove =>
      Markdown.lines(
        Vector(
          s"removed ${answer.removed.map(_.shown).mkString(", ")} (${answer.bytes.shown} bytes)"
        )
      )
    case Tile =>
      Markdown.lines(
        Vector(
          s"tile ${asked._1.shown}/${asked._2.shown}/${asked._3.shown}/${asked._4.shown}: " +
            s"${answer._1.remaining().toString} bytes, ${answer._2.shown}, status ${answer._5.code.toString}"
        )
      )

  private def statusCodec: KindlingsJsonValueCodec[Basemap.Status] = summon[KindlingsJsonValueCodec[Basemap.Status]]
  private def statusShape: KindlingsSchema[Basemap.Status] = summon[KindlingsSchema[Basemap.Status]]
  private def removedCodec: KindlingsJsonValueCodec[Basemap.Removed] =
    summon[KindlingsJsonValueCodec[Basemap.Removed]]
  private def removedShape: KindlingsSchema[Basemap.Removed] = summon[KindlingsSchema[Basemap.Removed]]
  private def jobCodec: KindlingsJsonValueCodec[JobInfo] = summon[KindlingsJsonValueCodec[JobInfo]]
  private def jobShape: KindlingsSchema[JobInfo] = summon[KindlingsSchema[JobInfo]]

  def operation[I, O](declared: BasemapOperations[I, O]): Operation[I, O] = declared match
    case Status =>
      Operation(
        id = Operation.Id("basemap"),
        summary = Operation.Summary("what of the background map is downloaded, where, and at which zooms"),
        surfaces = restAndCli,
        exchange = Exchange.get(
          Input.empty.at("api", "basemap"),
          Output.body(Operation.json[Basemap.Status](using statusCodec, statusShape))
        )
      )
    case Fetch =>
      Operation(
        id = Operation.Id("basemap_fetch"),
        summary = Operation.Summary("download the background map's layers (job kind basemap-fetch, stoppable)"),
        surfaces = restAndCli,
        exchange = Exchange.post(
          Input
            .pair(
              Input.sextuple(
                Input.query(query[Basemap.LayerWire]("layer").default(Basemap.LayerWire("all"))),
                Input.query(query[Option[Basemap.Zoom]]("maxZoom")),
                Input.query(query[Option[Basemap.Zoom]]("terrainMaxZoom")),
                Input.query(query[Option[Basemap.Status.Bbox]]("bbox")),
                Input.query(query[Basemap.DryRun]("dryRun").default(Basemap.DryRun.Apply)),
                Input.query(query[Basemap.KeepAll]("keepAll").default(Basemap.KeepAll.Trim))
              ),
              Input.query(query[Option[Basemap.FocusName]]("focus"))
            )
            .map { case ((layer, maxZoom, terrainMaxZoom, bbox, dryRun, keepAll), focus) =>
              Basemap
                .FetchQuery(layer, maxZoom = maxZoom, terrainMaxZoom = terrainMaxZoom, bbox, dryRun, keepAll, focus)
            }(asked =>
              ((asked.layer, asked.maxZoom, asked.terrainMaxZoom, asked.bbox, asked.dryRun, asked.keepAll), asked.focus)
            )
            .at("api", "basemap", "fetch"),
          Output.body(Operation.json[JobInfo](using jobCodec, jobShape))
        )
      )
    case Remove =>
      Operation(
        id = Operation.Id("basemap_remove"),
        summary = Operation.Summary("delete downloaded basemap layers from the cache"),
        surfaces = restAndCli,
        exchange = Exchange.delete(
          Input
            .triple(
              Input.query(query[Basemap.LayerWire]("layer").default(Basemap.LayerWire("all"))),
              Input.query(query[Option[Basemap.FocusName]]("focus")),
              Input.query(query[Basemap.Cache]("cache").default(Basemap.Cache.Keep))
            )
            .map { case (layer, focus, cache) => Basemap.RemoveQuery(layer, focus, cache) }(asked =>
              (asked.layer, asked.focus, asked.cache)
            )
            .at("api", "basemap"),
          Output.body(Operation.json[Basemap.Removed](using removedCodec, removedShape))
        )
      )
    case Tile =>
      Operation(
        id = Operation.Id("basemap_tile"),
        summary = Operation.Summary("one stored tile of a basemap layer"),
        surfaces = restOnly,
        exchange = Exchange.get(
          Input
            .pair(
              Input.sextuple(
                Input.capture(path[Basemap.LayerWire]("layer")).at("api", "basemap"),
                Input.capture(path[Basemap.Zoom]("z")),
                Input.capture(path[Basemap.Tile.Column]("x")),
                Input.capture(path[Basemap.Tile.Row]("y")),
                Input.query(query[Option[Basemap.Tile.Layers]]("layers")),
                Input.query(query[Option[Basemap.Tile.Keys]]("keys"))
              ),
              Input.query(
                query[Option[Basemap.Tile.Version]]("v")
                  .description("the page's cache key: the layer's version when it asked; the stored tile answers")
              )
            )
            .map(parts => (parts._1._1, parts._1._2, parts._1._3, parts._1._4, parts._1._5, parts._1._6, parts._2))(
              asked => ((asked._1, asked._2, asked._3, asked._4, asked._5, asked._6), asked._7)
            ),
          Output.quintuple(
            Output.binary(byteBufferBody),
            Output.header(header[Basemap.Tile.ContentType](HeaderNames.ContentType)),
            Output.header(header[Option[Basemap.Tile.ContentEncoding]](HeaderNames.ContentEncoding)),
            Output.header(header[Basemap.Tile.CacheControl](HeaderNames.CacheControl)),
            Output.status
          )
        )
      )
