package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.raster.PmTilesLayout
import com.histmersion.util.http.Header
import com.histmersion.util.storage.{Content, Key}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import scala.util.Try

object DemandArchiveCache:
  final case class Saved(head: Vector[Byte], total: PmTiles.ByteCount, etag: Header.Value)

  def root(layer: Basemap.Layer): Key = layer match
    case Basemap.Layer.Terrain    => Key("terrain-cache/remote")
    case Basemap.Layer.Vector     => Key("vector-cache/remote")
    case Basemap.Layer.Bathymetry => Key("sea-cache/remote")
    case Basemap.Layer.Labels     => Key("labels-cache/remote")

  def bounded(
      store: BasemapStore^,
      key: Key,
      largest: PmTiles.ByteCount
  ): Either[Problems, Option[Vector[Byte]]] =
    store.statKey(key).flatMap {
      case Some(stat) if BasemapStore.Bytes.rawOf(stat.bytes) <= PmTiles.ByteCount.rawOf(largest) =>
        store.range(key, PmTiles.ByteOffset(0L), PmTiles.ByteCount.lift.carried(stat.bytes)).map(Some(_))
      case _ => Right(None)
    }

  def load(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      largest: PmTiles.ByteCount
  ): Either[Problems, Option[Saved]] =
    val path = root(source.layer)
    for
      metadata <- bounded(store, path / Key("remote.json"), largest)
      head <- bounded(
        store,
        path / Key("head.bin"),
        PmTiles.ByteCount.lifted(
          PmTiles.ByteCount.rawOf(largest).min(PmTilesLayout.Bytes.long(PmTilesLayout.prefix))
        )
      )
    yield
      for
        bytes <- metadata
        prefix <- head
        document <- Try(readFromString[Json](Content.ofVector(bytes).text)).toOption.flatMap(_.asObject)
        url <- document("url").flatMap(_.asString)
        if url == Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url))
        size <- document("size").flatMap(_.asNumber).flatMap(number => number.value.toLongOption)
        if size >= prefix.size.toLong && prefix.size >= 127
        tag <- document("etag").flatMap(_.asString)
        if tag.nonEmpty
        _ <- PmTiles.parseHeader(prefix.take(127)).toOption
      yield Saved(prefix, PmTiles.ByteCount.lifted(size), Header.Value.lift.carried(Basemap.Text.lifted(tag)))

  def write(store: BasemapStore^, key: Key, layer: Basemap.Layer, bytes: Vector[Byte]): Either[Problems, Unit] =
    store.at(key).write(layer, bytes)

  def save(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      saved: Saved
  ): Either[Problems, Unit] =
    val path = root(source.layer)
    val metadata = Json.obj(
      "url" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url))),
      "size" -> Json.fromLong(PmTiles.ByteCount.rawOf(saved.total)),
      "etag" -> Json.fromString(Basemap.Text.rawOf(Basemap.Text.lift.carried(saved.etag)))
    )
    for
      _ <- store.at(path / Key("head.bin")).write(source.layer, saved.head)
      _ <- store
        .at(path / Key("remote.json"))
        .write(source.layer, Content.utf8(writeToString(metadata)).toBytes.toVector)
    yield ()
