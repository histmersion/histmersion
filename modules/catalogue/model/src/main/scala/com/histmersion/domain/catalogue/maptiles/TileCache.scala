package com.histmersion
package domain.catalogue.maptiles

import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec

final class TileCache:
  private val state: AtomicReference[Vector[(MapTileService.CacheKey, Vector[Byte])]] = AtomicReference(Vector.empty)

  def get(key: MapTileService.CacheKey): Option[Vector[Byte]] =
    @tailrec def attempt(): Option[Vector[Byte]] =
      val before = state.get()
      val value = before.find(_._1 == key)
      val after = before.filterNot(_._1 == key) ++ value
      if state.compareAndSet(before, after) then value.map(_._2) else attempt()
    attempt()

  def put(key: MapTileService.CacheKey, bytes: Vector[Byte], limit: MapTileService.CacheBytes): Unit =
    @tailrec def attempt(): Unit =
      val before = state.get()
      val all = before.filterNot(_._1 == key) :+ (key -> bytes)
      val ceiling = MapTileService.CacheBytes.rawOf(limit).max(0)
      @tailrec def trimmed(
          rows: Vector[(MapTileService.CacheKey, Vector[Byte])],
          size: Long
      ): Vector[(MapTileService.CacheKey, Vector[Byte])] =
        rows.headOption match
          case Some((_, bytes)) if size > ceiling => trimmed(rows.drop(1), size - bytes.size)
          case _                                  => rows
      val after = trimmed(all, all.map(_._2.size.toLong).sum)
      if !state.compareAndSet(before, after) then attempt()
    attempt()

  def clear(): Unit = state.set(Vector.empty)
