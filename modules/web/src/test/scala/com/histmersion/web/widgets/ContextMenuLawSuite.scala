package com.histmersion
package web.widgets

import web.windows.Px

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class ContextMenuLawSuite extends FunSuite:
  private def screen: ContextMenu.Size = ContextMenu.Size(width = Px.of(1440), height = Px.of(900))

  private def placed(x: Double, y: Double, width: Double, height: Double): (Px, Px) =
    ContextMenu.place(
      at = ContextMenu.Spot(x = Px.of(x), y = Px.of(y)),
      menu = ContextMenu.Size(width = Px.of(width), height = Px.of(height)),
      viewport = screen
    )

  test("a menu that fits opens at the point"):
    assertEquals(placed(x = 100, y = 100, width = 230, height = 200), (Px.of(100), Px.of(100)))

  test("a menu that would leave the viewport flips to the other side of the point"):
    assertEquals(placed(x = 1400, y = 850, width = 230, height = 200), (Px.of(1170), Px.of(650)))

  test("a placed menu that fits the viewport stays inside it, margin included"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.choose(0.0, 1440.0), Gen.choose(0.0, 900.0), Gen.choose(50.0, 400.0), Gen.choose(20.0, 600.0)) {
        (x, y, width, height) =>
          val (left, top) = placed(x = x, y = y, width = width, height = height)
          ContextMenu.margin <= left && (left + Px.of(width) + ContextMenu.margin) <= Px.of(1440) &&
          ContextMenu.margin <= top && (top + Px.of(height) + ContextMenu.margin) <= Px.of(900)
      }
    )
    assert(result.passed, result.status.toString)
