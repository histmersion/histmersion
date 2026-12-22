package com.histmersion
package web.layout

import web.windows.{Desk, Px}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.abs

final class GestureLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val swipe = Drawer.Swipe(least = Px.of(40), ratio = Drawer.Ratio(1.5))

  private val offset: Gen[Double] = Gen.choose(-600.0, 600.0)

  private val travel: Gen[Drawer.Travel] =
    for
      across <- offset
      along <- offset
    yield Drawer.Travel(across = Px.of(across), along = Px.of(along))

  private val edge: Gen[Drawer.Edge] = Gen.oneOf(Drawer.Edge.values.toVector)

  private val stops = Sheet.Stops(peek = Sheet.Share(0.12), full = Sheet.Share(0.88))

  private val share: Gen[Sheet.Share] =
    Gen.choose(0.0, 1.0).map(part => Sheet.Share.of(part = Px.of(part), whole = Px.of(1)))

  private val sheet: Gen[Sheet] = Gen.oneOf(Sheet.values.toVector)

  private def mirrored(moved: Drawer.Travel): Drawer.Travel =
    Drawer.Travel(across = Px.of(0) - moved.across, along = moved.along)

  test("a swipe toward the middle opens a drawer, one toward its edge closes it"):
    val inward = Drawer.Travel(across = Px.of(120), along = Px.of(10))
    assert(Drawer.Edge.Left.opens(inward, swipe))
    assert(!Drawer.Edge.Left.closes(inward, swipe))
    assert(Drawer.Edge.Right.closes(inward, swipe))
    assert(!Drawer.Edge.Right.opens(inward, swipe))
    assertEquals(Drawer.Filters.edge, Drawer.Edge.Left)
    assertEquals(Drawer.MapTools.edge, Drawer.Edge.Right)

  test("opening and closing never both hold"):
    holds(Prop.forAll(edge, travel)((side, moved) => !(side.opens(moved, swipe) && side.closes(moved, swipe))))

  test("the two edges mirror each other"):
    holds(Prop.forAll(travel) { moved =>
      Drawer.Edge.Left.opens(moved, swipe) == Drawer.Edge.Right.opens(mirrored(moved), swipe) &&
      Drawer.Edge.Left.closes(moved, swipe) == Drawer.Edge.Right.closes(mirrored(moved), swipe)
    })

  test("a short or mostly vertical movement is no swipe"):
    holds(Prop.forAll(edge, Gen.choose(-39.0, 39.0), offset) { (side, across, along) =>
      val short = Drawer.Travel(across = Px.of(across), along = Px.of(along))
      !side.opens(short, swipe) && !side.closes(short, swipe)
    })
    holds(Prop.forAll(edge, offset) { (side, across) =>
      val steep = Drawer.Travel(across = Px.of(across), along = Px.of(across * 1.5))
      !side.opens(steep, swipe) && !side.closes(steep, swipe)
    })

  test("a gesture's travel is where the pointer went from where it started"):
    holds(Prop.forAll(offset, offset, offset, offset) { (x, y, dx, dy) =>
      val gesture = Drawer.Gesture(Drawer.PointerId.of(7), Desk.Pointer(x = Px.of(x), y = Px.of(y)))
      val moved = gesture.travel(Desk.Pointer(x = Px.of(x + dx), y = Px.of(y + dy)))
      (moved.across - Px.of(dx)).magnitude <= Px.of(1e-6) && (moved.along - Px.of(dy)).magnitude <= Px.of(1e-6)
    })
    val gesture = Drawer.Gesture(Drawer.PointerId.of(7), Desk.Pointer(x = Px.of(0), y = Px.of(0)))
    assert(gesture.same(Drawer.PointerId.of(7)))
    assert(!gesture.same(Drawer.PointerId.of(8)))

  test("a tap moves the sheet through its three heights and back"):
    holds(Prop.forAll(sheet)(shown => shown.next.next.next == shown && shown.next != shown))
    assertEquals(Sheet.values.toVector.map(_.next).toSet, Sheet.values.toSet)

  test("raising lifts only a peeking sheet, and raising twice is raising once"):
    holds(Prop.forAll(sheet)(shown => shown.raised.raised == shown.raised && shown.raised != Sheet.Peek))
    assertEquals(Sheet.Full.raised, Sheet.Full)

  test("a sheet's key reads back; anything else reads as nothing"):
    Sheet.values.foreach(shown => assertEquals(Sheet.keyed(shown.key), Some(shown)))
    assertEquals(Sheet.keyed("tall"), None)

  test("a release settles at the nearest height, and at a stop's own height on that stop"):
    assertEquals(stops.nearest(stops.peek), Sheet.Peek)
    assertEquals(stops.nearest(Sheet.Share.half), Sheet.Half)
    assertEquals(stops.nearest(stops.full), Sheet.Full)
    holds(Prop.forAll(share) { released =>
      val chosen = stops.nearest(released)
      val at = Map(Sheet.Peek -> stops.peek, Sheet.Half -> Sheet.Share.half, Sheet.Full -> stops.full)
      at.values.forall(other => at(chosen).distance(released) <= other.distance(released))
    })

  test("a tap without a drag steps on; a drag settles where it was released"):
    holds(Prop.forAll(sheet, share) { (shown, released) =>
      Sheet.settled(shown, None, stops) == shown.next &&
      Sheet.settled(shown, Some(released), stops) == stops.nearest(released)
    })

  test("the stops are the peek's share and what the full sheet leaves above it"):
    val measured = Sheet.Stops.of(peek = Px.of(100), fullGap = Px.of(200), whole = Px.of(1000))
    assert(measured.peek.distance(Sheet.Share(0.1)) < 1e-9)
    assert(measured.full.distance(Sheet.Share(0.8)) < 1e-9)
    assert(Sheet.Share.above(pointer = Px.of(250), whole = Px.of(1000)).distance(Sheet.Share(0.75)) < 1e-9)

  test("a grip drags only beyond its least movement, either way"):
    holds(Prop.forAll(Gen.choose(-600, 600), Gen.choose(-600, 600)) { (start, moved) =>
      val grip = Sheet.Grip(start = Px.of(start), least = Px.of(12))
      grip.dragged(Px.of(start + moved)) == (abs(moved) > 12) &&
      grip.dragged(Px.of(start + moved)) == grip.dragged(Px.of(start - moved))
    })

  test("a dragged sheet is never lower than its peek"):
    holds(Prop.forAll(offset, Gen.choose(1.0, 2000.0)) { (pointer, whole) =>
      Px.of(100) <= Sheet.live(pointer = Px.of(pointer), whole = Px.of(whole), peek = Px.of(100))
    })
