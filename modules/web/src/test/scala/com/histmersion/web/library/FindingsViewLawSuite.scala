package com.histmersion
package web.library

import web.kernel.map.Position

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.pow

final class FindingsViewLawSuite extends FunSuite:
  private def screen: FindingsView.Screen = FindingsView.Screen(width = 1440, height = 900, padding = 40, deepest = 9)

  test("no located finding gives no camera"):
    assertEquals(FindingsView.camera(FindingsView(Vector.empty), screen), None)

  test("one finding is shown at the deepest zoom the Library allows"):
    val camera =
      FindingsView.camera(FindingsView(Vector(Position.degrees(latitude = 37.6, longitude = 22.7))), screen).get
    assertEqualsDouble(camera.zoom.inLevels, 9.0, 1e-9)
    assertEqualsDouble(camera.centre.latitude.inDegrees, 37.6, 1e-9)

  test("the camera centres between the findings and zooms out as they spread"):
    val near = FindingsView(
      Vector(Position.degrees(latitude = 37, longitude = 22), Position.degrees(latitude = 38, longitude = 23))
    )
    val far = FindingsView(
      Vector(Position.degrees(latitude = 30, longitude = 10), Position.degrees(latitude = 45, longitude = 40))
    )
    val close = FindingsView.camera(near, screen).get
    val wide = FindingsView.camera(far, screen).get
    assertEqualsDouble(close.centre.longitude.inDegrees, 22.5, 1e-9)
    assert(wide.zoom.inLevels < close.zoom.inLevels)

  test("the fitted box always lies inside the view at the chosen zoom"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.choose(-60.0, 60.0), Gen.choose(-170.0, 170.0), Gen.choose(0.01, 20.0), Gen.choose(0.01, 20.0)) {
        (latitude, longitude, tall, wide) =>
          val view = FindingsView(
            Vector(
              Position.degrees(latitude = latitude, longitude = longitude),
              Position.degrees(latitude = latitude + tall, longitude = longitude + wide)
            )
          )
          FindingsView.camera(view, screen).forall { camera =>
            val shownDegrees = 360 * (1440 - 80) / (256 * pow(2, camera.zoom.inLevels))
            camera.zoom.inLevels >= 0 && camera.zoom.inLevels <= 9 && wide <= shownDegrees + 1e-6
          }
      }
    )
    assert(result.passed, result.status.toString)
