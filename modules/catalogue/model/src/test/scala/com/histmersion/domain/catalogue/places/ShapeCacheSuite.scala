package com.histmersion
package domain.catalogue.places

import domain.kernel.time.Year

import munit.FunSuite

final class ShapeCacheSuite extends FunSuite:
  private def key(id: String, version: ShapeCache.Version): ShapeCache.Key =
    ShapeCache.Key(Place.Id.lifted(id), Some(Year(100L)), version)
  private def shape(text: String): ShapeCache.Shape =
    ShapeCache.Shape(Some(Place.Geometry.lifted(text)), Place.HasBoundary.Bounded)
  private val first = ShapeCache.Version(1L)

  test("a kept shape answers only its own place, year and version"):
    val cache = ShapeCache(ShapeCache.Bytes(10000L))
    cache.put(key("a", first), shape("{}"))
    assertEquals(cache.get(key("a", first)), Some(shape("{}")))
    assertEquals(cache.get(key("a", ShapeCache.Version(2L))), None)
    assertEquals(cache.get(key("b", first)), None)

  test("past its bytes the least recently read shapes go first, and an empty cache keeps none"):
    val cache = ShapeCache(ShapeCache.Bytes(400L))
    cache.put(key("a", first), shape("x" * 60))
    cache.put(key("b", first), shape("y" * 60))
    assert(cache.get(key("a", first)).nonEmpty)
    cache.put(key("c", first), shape("z" * 60))
    assertEquals(cache.get(key("b", first)), None)
    assert(cache.get(key("a", first)).nonEmpty && cache.get(key("c", first)).nonEmpty)
    val off = ShapeCache.off
    off.put(key("a", first), shape("{}"))
    assertEquals(off.get(key("a", first)), None)
