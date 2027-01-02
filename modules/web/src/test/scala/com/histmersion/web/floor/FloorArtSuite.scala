package com.histmersion
package web.floor

import api.automation.floor.FloorView
import web.floor.FloorArt.{Figure, Ink, Look, Mark}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.abs

final class FloorArtSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(200), property)
    assert(result.passed, result.status.toString)

  private val looks: Gen[Look] =
    for
      building <- Gen.oneOf(FloorView.Building.values.toVector)
      models <- Gen.oneOf(true, false)
      active <- Gen.oneOf(true, false)
      waiting <- Gen.oneOf(true, false)
      autopilot <- Gen.oneOf(true, false)
      count <- Gen.choose(0, 200)
      phase <- Gen.option(Gen.choose(0.0, 0.999))
    yield Look(
      building = building,
      models = models,
      active = active,
      waiting = waiting,
      autopilot = autopilot,
      count = count,
      phase = phase
    )

  private def grounded(figure: Figure): Vector[FloorArt.P3] = figure match
    case Figure.Face(points, _)          => points
    case Figure.Rod((from, to), _, _, _) => Vector(from, to)
    case Figure.Sprite(anchor, _)        => Vector(anchor)

  private def sparks(drawing: FloorArt.Drawing): Int = drawing.figures.count {
    case Figure.Sprite(_, marks) =>
      marks.exists {
        case Mark.Poly(_, Ink.Spark, _) => true
        case Mark.Poly(_, _, _) | Mark.Box(_, _, _, _) | Mark.Dot(_, _, _) | Mark.Oval(_, _, _, _, _, _) |
            Mark.Stroke(_, _, _) =>
          false
      }
    case Figure.Face(_, _) | Figure.Rod(_, _, _, _) => false
  }

  test("every building stands inside its own plot, above the ground"):
    holds(Prop.forAll(looks) { look =>
      FloorArt
        .building(look)
        .figures
        .flatMap(grounded)
        .forall(point => point.i >= -0.5 && point.i <= 0.5 && point.j >= -0.5 && point.j <= 0.5 && point.z >= 0)
    })

  test("a building's drawing depends only on what it is told: the same look draws the same shapes"):
    holds(Prop.forAll(looks)(look => FloorArt.building(look) == FloorArt.building(look)))

  private def restated(look: Look, models: Boolean, phase: Option[Double]): Look = Look(
    building = look.building,
    models = models,
    active = look.active,
    waiting = look.waiting,
    autopilot = look.autopilot,
    count = look.count,
    phase = phase
  )

  test("a spark on a mast marks every model-backed station and no other"):
    holds(Prop.forAll(looks) { look =>
      val modelled = sparks(FloorArt.building(restated(look, models = true, look.phase)))
      val plain = sparks(FloorArt.building(restated(look, models = false, look.phase)))
      val carries = look.building match
        case FloorView.Building.Shed | FloorView.Building.Booth | FloorView.Building.Tray | FloorView.Building.Tower =>
          0
        case FloorView.Building.Radar | FloorView.Building.Library | FloorView.Building.Drafting |
            FloorView.Building.Board | FloorView.Building.Writer | FloorView.Building.Magnifier |
            FloorView.Building.Workshop =>
          1
      modelled == carries && plain == 0
    })

  test("the queue is stacked over the roof, never below the plot"):
    holds(Prop.forAll(looks)(look => FloorArt.building(look).roof < 0))

  test("motion moves parts, never adds or removes one: a reduced-motion floor draws the same pieces at rest"):
    holds(Prop.forAll(looks, Gen.choose(0.0, 0.999)) { (look, phase) =>
      val moving = FloorArt.building(restated(look, look.models, Some(phase)))
      val still = FloorArt.building(restated(look, look.models, None))
      moving.figures.size == still.figures.size
    })

  private def path: Vector[FloorLayout.Point] = Vector(
    FloorLayout.Point(i = 0.46, j = 0),
    FloorLayout.Point(i = 1.5, j = 0),
    FloorLayout.Point(i = 1.5, j = 3),
    FloorLayout.Point(i = 2.54, j = 3)
  )

  private def faces(tape: FloorArt.Tape, wanted: Ink): Int = tape.figures.count {
    case Figure.Face(_, ink)                          => ink == wanted
    case Figure.Rod(_, _, _, _) | Figure.Sprite(_, _) => false
  }

  test("an idle tape has no arrows; every other status carries arrows"):
    FloorView.Status.values.foreach { status =>
      val tape = FloorArt.tape(path, status, 0.12, None)
      val arrows = faces(tape, Ink.Tape(status)) > path.size - 1
      assertEquals(arrows, status != FloorView.Status.Idle, status.toString)
    }

  test("only a stopped tape carries a stop bar"):
    FloorView.Status.values.foreach(status =>
      assertEquals(
        faces(FloorArt.tape(path, status, 0.12, None), Ink.StopBar),
        if status == FloorView.Status.Issue then 1 else 0
      )
    )

  test("a tape lies on the ground inside its band: every stripe and arrow is clipped to the segment it paints"):
    holds(
      Prop.forAll(
        Gen.oneOf(FloorView.Status.values.toVector),
        Gen.choose(0.1, 0.17),
        Gen.option(Gen.choose(0.0, 0.99))
      ) { (status, width, phase) =>
        FloorArt.tape(path, status, width, phase).figures.forall {
          case Figure.Face(points, Ink.StopBar) => points.forall(_.z == 0)
          case Figure.Face(points, _)           =>
            points.forall(point =>
              point.z == 0 && point.i >= 0.46 - 1e-9 && point.i <= 2.54 + 1e-9 && point.j >= -width - 1e-9 &&
                point.j <= 3 + width + 1e-9
            )
          case Figure.Rod(_, _, _, _) | Figure.Sprite(_, _) => true
        }
      }
    )

  test("a still tape is the same drawing whatever the clock says; a working one moves"):
    FloorView.Status.values.foreach { status =>
      val first = FloorArt.tape(path, status, 0.12, Some(0.1))
      val later = FloorArt.tape(path, status, 0.12, Some(0.6))
      assertEquals(first == later, status != FloorView.Status.Working, status.toString)
    }

  test("the band widens with the receiving queue, and stops widening"):
    assert(FloorArt.halfWidth(0) < FloorArt.halfWidth(10))
    assert(FloorArt.halfWidth(10) <= FloorArt.halfWidth(1000))
    assertEquals(FloorArt.halfWidth(1000000), 0.17)

  test("clipping keeps a polygon inside its window"):
    holds(Prop.forAll(Gen.listOfN(5, Gen.zip(Gen.choose(-3.0, 3.0), Gen.choose(-3.0, 3.0)))) { corners =>
      val polygon = corners.toVector.map((i, j) => FloorLayout.Point(i = i, j = j))
      FloorArt
        .clip(polygon, (FloorLayout.Point(i = -1, j = -1), FloorLayout.Point(i = 1, j = 1)))
        .forall(point => point.i >= -1 - 1e-9 && point.i <= 1 + 1e-9 && point.j >= -1 - 1e-9 && point.j <= 1 + 1e-9)
    })

  private def tints: Gen[FloorTint] =
    for
      red <- Gen.choose(0, 255)
      green <- Gen.choose(0, 255)
      blue <- Gen.choose(0, 255)
    yield FloorTint(red = red.toDouble, green = green.toDouble, blue = blue.toDouble)

  test("a tint reads back from both forms the stylesheet and the painter write"):
    holds(
      Prop.forAll(tints)(tint => FloorTint.parse(tint.css) == Some(tint) && FloorTint.parse(tint.hex) == Some(tint))
    )
    assertEquals(FloorTint.parse("not a colour"), None)

  test("mixing moves a tint toward another by the share given"):
    holds(Prop.forAll(tints, tints) { (one, other) =>
      one.toward(other, 0) == one && one.toward(other, 1) == other &&
      abs(one.toward(other, 0.5).red - (one.red + other.red) / 2) < 1e-9
    })

  test("contrast is symmetric and black on white is 21:1"):
    val black = FloorTint(red = 0, green = 0, blue = 0)
    val white = FloorTint(red = 255, green = 255, blue = 255)
    assertEqualsDouble(black.contrast(white), 21.0, 0.01)
    assertEqualsDouble(white.contrast(black), black.contrast(white), 1e-12)
