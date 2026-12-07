package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.Key
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability

trait BasemapStore extends SharedCapability:
  def where: BasemapStore.Where
  def keyOf(layer: Basemap.Layer): Key
  def list: Either[Problems, Vector[Key]]
  def read(layer: Basemap.Layer): Either[Problems, Option[Vector[Byte]]]
  def write(layer: Basemap.Layer, bytes: Vector[Byte]): Either[Problems, Unit]
  def delete(layer: Basemap.Layer): Either[Problems, BasemapStore.Bytes]
  def open(layer: Basemap.Layer): Either[Problems, Option[PmTiles.File]]
  def writeParts(layer: Basemap.Layer, prefix: Vector[Byte], parts: BasemapStore.Parts^): Either[Problems, Unit]
  def metadata(layer: Basemap.Layer): Either[Problems, Option[BasemapStore.Metadata]]
  def tile(
      layer: Basemap.Layer,
      zoom: Basemap.Zoom,
      x: Basemap.Tile.Column,
      y: Basemap.Tile.Row
  ): Either[Problems, Option[Basemap.TileAnswer]]

object BasemapStore:
  trait Parts extends SharedCapability:
    def next(): Either[Problems, Option[Vector[Byte]]]

  final case class Metadata(
      bytes: Bytes,
      version: Basemap.Text,
      header: Option[PmTiles.Header],
      error: Option[Basemap.Text]
  )
  type Where = Where.T
  object Where extends Newtype[String, Pure]:
    private[basemap] def lifted(raw: String): Where = carry(raw)
    private[basemap] def rawOf(value: Where): String = unwrap(value)

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    private[basemap] def lifted(raw: Long): Bytes = carry(raw)
    private[basemap] def rawOf(value: Bytes): Long = unwrap(value)
