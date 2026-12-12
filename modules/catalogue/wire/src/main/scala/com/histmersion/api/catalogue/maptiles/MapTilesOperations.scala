package com.histmersion
package api.catalogue.maptiles

import api.catalogue.events.EventsOperations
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
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.{HeaderNames, StatusCode}
import sttp.tapir.{byteBufferBody, header, path, query}

import java.nio.ByteBuffer

sealed trait MapTilesOperations[I, O]

object MapTilesOperations extends Catalogue[MapTilesOperations], Rendered[MapTilesOperations]:
  case object Tile extends MapTilesOperations[Request, Response] with Requires[Permission.CatalogueRead]

  final case class Address(layer: Layer, zoom: Zoom, column: Column, row: Row)
  final case class Filters(
      siteType: Option[SiteType],
      provider: Option[Provider],
      license: Option[License],
      undated: Undated
  )
  final case class Request(
      address: Address,
      events: EventsOperations.ListInput,
      filters: Filters,
      ifNoneMatch: Option[Etag]
  )
  type Response = (ByteBuffer, ContentType, Etag, CacheControl, StatusCode)

  enum Undated derives CanEqual:
    case Include, Exclude

  type Layer = Layer.T
  object Layer extends Newtype[String, Pure]
  type Zoom = Zoom.T
  object Zoom extends Newtype[Int, Pure]
  type Column = Column.T
  object Column extends Newtype[Long, Pure]
  type Row = Row.T
  object Row extends Newtype[Long, Pure]
  type SiteType = SiteType.T
  object SiteType extends Newtype[String, Pure]
  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]
  type License = License.T
  object License extends Newtype[String, Pure]
  type Etag = Etag.T
  object Etag extends Newtype[String, Pure]
  type ContentType = ContentType.T
  object ContentType extends Newtype[String, Pure]
  type CacheControl = CacheControl.T
  object CacheControl extends Newtype[String, Pure]

  override def words[I, O](declared: MapTilesOperations[I, O]): Vector[Command.Word] = declared match
    case Tile => Vector(Command.Word("tiles"), Command.Word("tile"))

  override def guidance[I, O](declared: MapTilesOperations[I, O]): Option[Operation.Guidance] = None

  def operations: Vector[Catalogue.Declared[MapTilesOperations, ?, ?]] = Vector(declare(Tile))

  override def markdown[I, O](declared: MapTilesOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Tile => Markdown.lines(Vector(s"${answer._1.remaining().toString} tile bytes"))

  def operation[I, O](declared: MapTilesOperations[I, O]): Operation[I, O] = declared match
    case Tile =>
      val address = Input
        .quadruple(
          Input.capture(path[Layer]("layer")).at("api", "tiles"),
          Input.capture(path[Zoom]("z")),
          Input.capture(path[Column]("x")),
          Input.capture(path[Row]("y"))
        )
        .map { case (layer, zoom, column, row) => Address(layer, zoom, column, row) }(a =>
          (a.layer, a.zoom, a.column, a.row)
        )
      val filters = Input
        .quadruple(
          Input.query(query[Option[SiteType]]("siteType")),
          Input.query(query[Option[Provider]]("provider")),
          Input.query(query[Option[License]]("license")),
          Input.query(query[Option[Boolean]]("undated"))
        )
        .map { case (siteType, provider, license, undated) =>
          Filters(siteType, provider, license, if undated.contains(true) then Undated.Include else Undated.Exclude)
        }(f => (f.siteType, f.provider, f.license, Option.when(f.undated == Undated.Include)(true)))
      val request = Input
        .quadruple(
          address,
          EventsOperations.listInputs,
          filters,
          Input.header(header[Option[Etag]](HeaderNames.IfNoneMatch))
        )
        .map[Request](parts => Request(parts._1, parts._2, parts._3, parts._4))(r =>
          (r.address, r.events, r.filters, r.ifNoneMatch)
        )
      Operation(
        id = Operation.Id("map_tile"),
        summary = Operation.Summary("a vector tile of catalogue sites or events"),
        surfaces = Surfaces
          .Only(NonEmptyVector.one(Surface.Rest), Rationale("vector tiles are binary map resources served over HTTP")),
        exchange = Exchange.get(
          request,
          Output.quintuple(
            Output.binary(byteBufferBody),
            Output.header(header[ContentType](HeaderNames.ContentType)),
            Output.header(header[Etag](HeaderNames.Etag)),
            Output.header(header[CacheControl](HeaderNames.CacheControl)),
            Output.status
          )
        )
      )
