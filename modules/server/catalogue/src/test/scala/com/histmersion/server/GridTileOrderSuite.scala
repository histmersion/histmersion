package com.histmersion
package server

import domain.catalogue.maptiles.{MapTileService, MvtWriter, TileCoord, TileFeatures, TileGrid}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import scala.util.Try

final class GridTileOrderSuite extends FunSuite:
  private val grid = TileGrid(TileCoord.Zoom(14), TileGrid.MaxPoints(1), TileGrid.CellPixels(64), MvtWriter().extent)
  private val zoom = TileFeatures.Key.Zoom -> TileFeatures.Value.Whole(TileFeatures.Whole(0L))
  private val a = TileFeatures.Point(
    TileFeatures.X(100),
    TileFeatures.Y(600),
    Vector(
      zoom,
      TileFeatures.Key.Key -> TileFeatures.Value.Text(TileFeatures.Text("c0/0/1")),
      TileFeatures.Key.Count -> TileFeatures.Value.Whole(TileFeatures.Whole(3L))
    )
  )
  private val b = TileFeatures.Point(
    TileFeatures.X(600),
    TileFeatures.Y(100),
    Vector(
      zoom,
      TileFeatures.Key.Key -> TileFeatures.Value.Text(TileFeatures.Text("c0/1/0")),
      TileFeatures.Key.Count -> TileFeatures.Value.Whole(TileFeatures.Whole(2L))
    )
  )
  private val item = TileFeatures.Point(
    TileFeatures.X(1300),
    TileFeatures.Y(200),
    Vector(
      zoom,
      TileFeatures.Key.Key -> TileFeatures.Value.Text(TileFeatures.Text("zz_item")),
      TileFeatures.Key.Id -> TileFeatures.Value.Text(TileFeatures.Text("zz_item"))
    )
  )

  private def encoded(points: Vector[TileFeatures.Point]): Vector[Byte] =
    MvtWriter().encode(MapTileService.Layer.Sites, TileFeatures(points)).toOption.get

  test("actual cluster cells and mixed singleton cells follow the InMemory grid order"):
    val next = encoded(Vector(a, b, item))
    val master = encoded(Vector(item, b, a))
    assert(CapturedTileOrder.verdict(next = next, master = master).isEmpty)
    assert(GridTileOrder.verdict(next = next, master = master, "0/0/0", grid).nonEmpty)
    assert(GridTileOrder.verdict(next = master, master = next, "0/0/0", grid).isEmpty)

  test("the actual cluster key must agree with the requested coordinate and feature position"):
    val moved = a.modify(_.x).setTo(TileFeatures.X(600))
    assert(
      Try(
        GridTileOrder.verdict(next = encoded(Vector(moved, b)), master = encoded(Vector(b, moved)), "0/0/0", grid)
      ).isFailure
    )
    assert(
      Try(GridTileOrder.verdict(next = encoded(Vector(a, b)), master = encoded(Vector(b, a)), "1/1/0", grid)).isFailure
    )

  test("changed cluster geometry and feature multiplicity fail the strict field gate"):
    val moved = a.modify(_.y).setTo(TileFeatures.Y(601))
    assert(
      GridTileOrder.verdict(next = encoded(Vector(moved, b)), master = encoded(Vector(b, a)), "0/0/0", grid).isEmpty
    )
    assert(
      Try(
        GridTileOrder.verdict(next = encoded(Vector(a, b, b)), master = encoded(Vector(b, a, b)), "0/0/0", grid)
      ).toOption.flatten.isEmpty
    )
