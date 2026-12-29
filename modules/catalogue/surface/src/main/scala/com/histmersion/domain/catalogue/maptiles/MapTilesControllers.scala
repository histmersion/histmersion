package com.histmersion
package domain.catalogue.maptiles

import api.catalogue.events.EventsOperations
import api.catalogue.maptiles.MapTilesOperations
import domain.catalogue.events.{Event, EventsControllers}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import sttp.model.StatusCode

import java.nio.ByteBuffer

final class MapTilesControllers(tiles: MapTileService, events: EventsControllers):
  def tile(
      request: MapTilesOperations.Request
  )(using Granted.CatalogueRead): Either[Problems, MapTilesOperations.Response] =
    for
      layer <- MapTileService.Layer
        .parse(TileFeatures.Text.lift.carried(request.address.layer))
        .left
        .map(NonEmptyVector.one)
      query <- events.queryOf(MapTilesControllers.selection(request, layer))
      found <- tiles.tile(
        MapTileService.Query(
          layer = layer,
          zoom = TileCoord.Zoom.lift.carried(request.address.zoom),
          column = TileCoord.Column.lift.carried(request.address.column),
          row = TileCoord.Row.lift.carried(request.address.row),
          events = query,
          siteType = request.filters.siteType.map(TileFeatures.Text.lift.carried(_)),
          provider = request.filters.provider.map(TileFeatures.Text.lift.carried(_)),
          license = request.filters.license.map(TileFeatures.Text.lift.carried(_)),
          undated = if request.filters.undated == MapTilesOperations.Undated.Include then MapTileService.Undated.Include
          else MapTileService.Undated.Exclude,
          ifNoneMatch = request.ifNoneMatch.map(MapTileService.Etag.lift.carried(_)),
          requested = Some(MapTilesControllers.requested(request, query))
        )
      )
    yield (
      MapTilesControllers.buffer(found.bytes),
      MapTilesOperations.ContentType("application/vnd.mapbox-vector-tile"),
      MapTilesOperations.Etag.lift.carried(found.etag),
      MapTilesOperations.CacheControl("no-cache"),
      if found.status == MapTileService.Status.NotModified then StatusCode.NotModified else StatusCode.Ok
    )

object MapTilesControllers:
  private def selection(request: MapTilesOperations.Request, layer: MapTileService.Layer): EventsOperations.ListInput =
    if layer == MapTileService.Layer.Events then request.events
    else
      val (_, _, _, from, to, _, _, _, _, kind, _, _, _, _, _, _) = request.events
      (
        None,
        Vector.empty,
        Vector.empty,
        from,
        to,
        None,
        None,
        None,
        None,
        kind,
        None,
        None,
        None,
        None,
        None,
        EventsOperations.SourceFacets.none
      )

  private def requested(request: MapTilesOperations.Request, query: Event.Query): MapTileService.Requested =
    val (q, tags, places, _, _, _, _, title, text, kind, historicity, _, tier, context, _, _) = request.events
    val original = query
      .modify(_.filter.q)
      .setTo(q.map(Event.Query.Filter.Q.lift.carried(_)))
      .modify(_.filter.tags)
      .setTo(tags.map(Event.Query.Filter.Tags.lift.carried(_)))
      .modify(_.filter.places)
      .setTo(places.map(Event.Query.Filter.Places.lift.carried(_)))
      .modify(_.filter.title)
      .setTo(title.map(Event.Query.Filter.Title.lift.carried(_)))
      .modify(_.text)
      .setTo(text.map(Event.Query.Text.lift.carried(_)))
      .modify(_.kind)
      .setTo(kind.map(Event.Query.Kind.lift.carried(_)))
      .modify(_.historicity)
      .setTo(historicity.map(Event.Query.Historicity.lift.carried(_)))
      .modify(_.tier)
      .setTo(tier.map(Event.Query.Tier.lift.carried(_)))
    MapTileService.Requested(
      original,
      context.map(value => if value then Event.Query.Context.On else Event.Query.Context.Off)
    )

  private def buffer(bytes: Vector[Byte]): ByteBuffer =
    val buffer = ByteBuffer.allocate(bytes.size)
    bytes.foreach { byte =>
      val _ = buffer.put(byte)
    }
    buffer.flip()
