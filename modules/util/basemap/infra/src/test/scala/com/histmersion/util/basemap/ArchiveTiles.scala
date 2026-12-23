package com.histmersion
package util.basemap

import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final case class ArchiveTiles(header: PmTiles.Header, tiles: Map[ArchiveTiles.Address, Vector[Byte]], metadata: Json):
  def zooms: Set[Int] = tiles.keySet.map(_.zoom)
  def maxZoom: Int = PmTiles.Zoom.rawOf(header.maxZoom)
  def minZoom: Int = PmTiles.Zoom.rawOf(header.minZoom)
  def bounds: (Double, Double, Double, Double) =
    (
      PmTiles.Header.E7.rawOf(header.minLon),
      PmTiles.Header.E7.rawOf(header.minLat),
      PmTiles.Header.E7.rawOf(header.maxLon),
      PmTiles.Header.E7.rawOf(header.maxLat)
    )
  def attribution: Option[String] = metadata.asObject.flatMap(_("attribution")).flatMap(_.asString)
  def own(name: String): Option[String] =
    mine(name).flatMap(_.asString)
  def ownFlag(name: String): Option[Boolean] = mine(name).flatMap(_.asBoolean)
  private def mine(name: String): Option[Json] =
    metadata.asObject.flatMap(_("histmersion")).flatMap(_.asObject).flatMap(_(name))

object ArchiveTiles:
  final case class Address(zoom: Int, column: Long, row: Long)

  object Address:
    def of(id: PmTiles.Entry.TileId): Address =
      val (zoom, column, row) = PmTiles.zxy(id)
      Address(
        zoom = PmTiles.Zoom.rawOf(zoom),
        column = PmTiles.TileColumn.rawOf(column),
        row = PmTiles.TileRow.rawOf(row)
      )

  def read(archive: Vector[Byte]): Either[PmTiles.Problem, ArchiveTiles] =
    for
      file <- PmTiles.File.open(archive)
      header = file.header
      stored <- PmTiles.slice(archive, header.metadataOffset, header.metadataLength)
      plain <- PmTiles.decompress(stored, header.internalCompression)
      tiles <- collected(file)
    yield ArchiveTiles(header, tiles, readFromString[Json](Content.ofVector(plain).text))

  private def collected(file: PmTiles.File): Either[PmTiles.Problem, Map[Address, Vector[Byte]]] =
    val addresses =
      for
        zoom <- PmTiles.Zoom.rawOf(file.header.minZoom) to PmTiles.Zoom.rawOf(file.header.maxZoom)
        column <- 0L until (1L << zoom)
        row <- 0L until (1L << zoom)
      yield Address(zoom = zoom, column = column, row = row)
    val found = Map.newBuilder[Address, Vector[Byte]]
    val pending = addresses.iterator
    var failure: Option[PmTiles.Problem] = None
    while pending.hasNext && failure.isEmpty do
      val address = pending.next()
      file.tile(
        PmTiles.Zoom.lifted(address.zoom),
        PmTiles.TileColumn.lifted(address.column),
        PmTiles.TileRow.lifted(address.row)
      ) match
        case Right(Some(bytes)) => found += address -> bytes
        case Right(None)        => ()
        case Left(problem)      => failure = Some(problem)
    failure.toLeft(found.result())

  def decoded(bytes: Vector[Byte]): Vector[Byte] =
    if PmTiles.isGzip(bytes) then PmTiles.gunzip(bytes).getOrElse(bytes) else bytes
