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

object BasemapStore:
  type Where = Where.T
  object Where extends Newtype[String, Pure]:
    private[basemap] def lifted(raw: String): Where = carry(raw)
    private[basemap] def rawOf(value: Where): String = unwrap(value)

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    private[basemap] def lifted(raw: Long): Bytes = carry(raw)
    private[basemap] def rawOf(value: Bytes): Long = unwrap(value)
