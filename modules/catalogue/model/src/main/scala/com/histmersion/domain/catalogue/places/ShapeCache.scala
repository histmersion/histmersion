package com.histmersion
package domain.catalogue.places

import domain.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec

final class ShapeCache(limit: ShapeCache.Bytes):
  private val state: AtomicReference[Vector[(ShapeCache.Key, ShapeCache.Shape)]] = AtomicReference(Vector.empty)

  def get(key: ShapeCache.Key): Option[ShapeCache.Shape] =
    @tailrec def attempt(): Option[ShapeCache.Shape] =
      val before = state.get()
      val value = before.find(_._1 == key)
      val after = before.filterNot(_._1 == key) ++ value
      if state.compareAndSet(before, after) then value.map(_._2) else attempt()
    attempt()

  def put(key: ShapeCache.Key, shape: ShapeCache.Shape): Unit =
    @tailrec def attempt(): Unit =
      val before = state.get()
      val all = before.filterNot(_._1 == key) :+ (key -> shape)
      val ceiling = ShapeCache.Bytes.rawOf(limit).max(0L)
      @tailrec def trimmed(
          rows: Vector[(ShapeCache.Key, ShapeCache.Shape)],
          size: Long
      ): Vector[(ShapeCache.Key, ShapeCache.Shape)] =
        rows.headOption match
          case Some((_, oldest)) if size > ceiling => trimmed(rows.drop(1), size - oldest.size)
          case _                                   => rows
      val after = trimmed(all, all.map(_._2.size).sum)
      if !state.compareAndSet(before, after) then attempt()
    attempt()

object ShapeCache:
  def apply(limit: Bytes): ShapeCache = new ShapeCache(limit)

  def off: ShapeCache = ShapeCache(Bytes(0L))

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    private[places] def rawOf(value: Bytes): Long = unwrap(value)

  type Version = Version.T
  object Version extends Newtype[Long, Pure]

  final case class Key(place: Place.Id, asOf: Option[Year], version: Version) derives CanEqual

  final case class Shape(geometry: Option[Place.Geometry], bounded: Place.HasBoundary) derives CanEqual:
    private[ShapeCache] def size: Long =
      geometry.fold(0L)(found => Place.Geometry.rawOf(found).length.toLong * 2L) + 64L
