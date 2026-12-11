package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.Key
import com.histmersion.util.http.Url
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability
import java.time.Instant

trait BasemapStore extends SharedCapability:
  def where: BasemapStore.Where
  def keyOf(layer: Basemap.Layer): Key
  def statKey(key: Key): Either[Problems, Option[BasemapStore.Stat]]
  def usable: Either[Problems, Option[BasemapStore.Bytes]]
  def touch(key: Key, at: BasemapStore.Touched): Either[Problems, Unit]
  def deleteTree(key: Key): Either[Problems, BasemapStore.Bytes]
  def at(key: Key): BasemapStore^
  def children(prefix: Key): Either[Problems, Vector[Key]]
  def list: Either[Problems, Vector[Key]]
  def read(layer: Basemap.Layer): Either[Problems, Option[Vector[Byte]]]
  def range(key: Key, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]]
  def write(layer: Basemap.Layer, bytes: Vector[Byte]): Either[Problems, Unit]
  def delete(layer: Basemap.Layer): Either[Problems, BasemapStore.Bytes]
  def open(layer: Basemap.Layer): Either[Problems, Option[PmTiles.File]]
  def writeParts(layer: Basemap.Layer, prefix: Vector[Byte], parts: BasemapStore.Parts^): Either[Problems, Unit]
  def copyTo(layer: Basemap.Layer, writer: BasemapStore.Writer^, block: PmTiles.ByteCount): Either[Problems, Unit]
  def writeStreaming(layer: Basemap.Layer, producer: BasemapStore.Producer^): Either[Problems, Unit]
  def metadata(layer: Basemap.Layer): Either[Problems, Option[BasemapStore.Metadata]]
  def tile(
      layer: Basemap.Layer,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Option[Basemap.TileAnswer]]

object BasemapStore:
  type Touched = Touched.T
  object Touched extends Newtype[Instant, Pure]:
    private[basemap] def lifted(raw: Instant): Touched = carry(raw)
    private[basemap] def rawOf(touched: Touched): Instant = unwrap(touched)

  final case class Stat(bytes: Bytes, modified: Modified)
  type Modified = Modified.T
  object Modified extends Newtype[Long, Pure]:
    private[basemap] def rawOf(modified: Modified): Long = unwrap(modified)

  trait Writer extends SharedCapability:
    def append(bytes: Vector[Byte]): Either[Problems, Unit]

  trait Producer extends SharedCapability:
    def produce(writer: Writer^): Either[Problems, Unit]

  trait Parts extends SharedCapability:
    def next(): Either[Problems, Option[Vector[Byte]]]

  final case class VectorPolicy(keepAll: Basemap.KeepAll, drop: Option[Basemap.VectorDrop], url: Option[Url])
  final case class Provenance(
      build: Option[Basemap.Text],
      fetchedAt: Option[Basemap.Text],
      vector: Option[VectorPolicy]
  )

  final case class Metadata(
      bytes: Bytes,
      version: Basemap.Text,
      header: Option[PmTiles.Header],
      error: Option[Basemap.Text],
      provenance: Option[Provenance] = None,
      attribution: Option[Basemap.Text] = None
  )
  type Where = Where.T
  object Where extends Newtype[String, Pure]:
    private[basemap] def lifted(raw: String): Where = carry(raw)
    private[basemap] def rawOf(value: Where): String = unwrap(value)

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    private[basemap] def lifted(raw: Long): Bytes = carry(raw)
    private[basemap] def rawOf(value: Bytes): Long = unwrap(value)
