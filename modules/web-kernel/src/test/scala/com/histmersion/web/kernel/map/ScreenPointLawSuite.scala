package com.histmersion
package web.kernel.map

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.abs

final class ScreenPointLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  test("project then unproject returns the same geographic position across the antimeridian"):
    holds(Prop.forAll(Gen.choose(-80.0, 80.0), Gen.choose(-179.0, 179.0), Gen.choose(0.0, 12.0)) {
      (latitude, longitude, zoom) =>
        val view = Viewport(
          Camera(Position.degrees(latitude = 30, longitude = 179), Zoom.level(zoom)),
          width = Viewport.Pixels.of(1000),
          height = Viewport.Pixels.of(700)
        )
        val original = Position.degrees(latitude = latitude, longitude = longitude)
        val result = view.unproject(view.project(original))
        abs(result.latitude.inDegrees - latitude) < 1e-8 && abs(result.longitude.inDegrees - longitude) < 1e-8
    })

  test("the camera centre projects to the viewport centre"):
    val camera = Camera(Position.degrees(latitude = 40, longitude = 20), Zoom.level(4))
    val view = Viewport(camera, width = Viewport.Pixels.of(1000), height = Viewport.Pixels.of(700))
    assertEquals(view.project(camera.centre), ScreenPoint.at(x = 500, y = 350))

  test("spiderfy produces one finite unique offset per point, with the requested separation"):
    holds(Prop.forAll(Gen.choose(2, 150), Gen.choose(1.0, 30.0)) { (count, separation) =>
      val offsets = ScreenPoint.ring(count, Viewport.Pixels.of(separation))
      offsets.size == count && offsets.distinct.size == count && offsets.forall(point =>
        point.x.number.isFinite && point.y.number.isFinite
      ) &&
      offsets.zip(offsets.drop(1) :+ offsets.head).forall((one, other) => one.distance(other) >= separation - 1e-8)
    })

  test("spiderfy of nothing is empty"):
    assertEquals(ScreenPoint.ring(0, Viewport.Pixels.of(20)), Vector.empty)
