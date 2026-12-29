package com.histmersion
package web.windows

import api.library.Citekey

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.annotation.tailrec

final class WindowsLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val pool: Vector[WindowKey] = Vector(
    WindowKey.About,
    WindowKey.Jobs,
    WindowKey.Log,
    WindowKey.Tasks,
    WindowKey.Source(Citekey("a")),
    WindowKey.Source(Citekey("b")),
    WindowKey.Graph(Citekey("a"))
  )

  private val key: Gen[WindowKey] = Gen.oneOf(pool)
  private val px: Gen[Px] = Gen.choose(-500.0, 3000.0).map(Px.of)
  private val area: Gen[Windows.Area] =
    for
      width <- Gen.choose(300.0, 2600.0)
      height <- Gen.choose(200.0, 1600.0)
    yield Windows.Area(width = Px.of(width), height = Px.of(height))

  private val step: Gen[Windows => Windows] = Gen.oneOf(
    key.map(chosen => (windows: Windows) => windows.open(chosen)),
    key.map(chosen => (windows: Windows) => windows.focus(chosen)),
    key.map(chosen => (windows: Windows) => windows.close(chosen)),
    key.map(chosen => (windows: Windows) => windows.minimise(chosen)),
    key.map(chosen => (windows: Windows) => windows.restore(chosen)),
    for
      chosen <- key
      left <- px
      top <- px
    yield (windows: Windows) => windows.moveTo(chosen, left = left, top = top),
    for
      chosen <- key
      width <- px
      height <- px
    yield (windows: Windows) => windows.resizeTo(chosen, width = width, height = height),
    area.map(resized => (windows: Windows) => windows.within(resized)),
    Gen.listOf(key).map(wanted => (windows: Windows) => windows.reconciled(wanted.toVector))
  )

  @tailrec private def applied(current: Windows, steps: List[Windows => Windows]): Windows = steps match
    case change :: later => applied(change(current), later)
    case Nil             => current

  private val windows: Gen[Windows] =
    for
      start <- area
      steps <- Gen.listOf(step)
    yield applied(Windows.none(start), steps)

  private val slack: Px = Px.of(0.000001)

  private def inside(frame: Windows.Frame, area: Windows.Area): Boolean =
    Px.of(0) <= frame.left && Px.of(0) <= frame.top && (frame.left + frame.width) <= (area.width + slack) &&
      (frame.top + frame.height) <= (area.height + slack) && Windows.Frame.minWidth <= frame.width &&
      Windows.Frame.minHeight <= frame.height

  test("whatever happens, every window is open once, ranks order them totally, and frames stay inside the area"):
    holds(Prop.forAll(windows) { windows =>
      val ranks = windows.placed.map(_.rank)
      windows.keys.distinct == windows.keys && ranks.distinct == ranks &&
      ranks.forall(rank => Ordering[Windows.Rank].lteq(rank, windows.top)) &&
      windows.placed.forall(placed => inside(placed.frame, windows.area))
    })

  test("opening an open window changes no set of windows and brings it to the top"):
    holds(Prop.forAll(windows, key) { (windows, chosen) =>
      val once = windows.open(chosen)
      val twice = once.open(chosen)
      twice.keys == once.keys && twice.uppermost == Some(chosen) && once.uppermost == Some(chosen)
    })

  test("closing a window just opened gives back the windows there were"):
    holds(Prop.forAll(windows, key) { (windows, chosen) =>
      windows.keys.contains(chosen) || windows.open(chosen).close(chosen).keys == windows.keys
    })

  test("minimising then restoring keeps every window and frame, the window shown again"):
    holds(Prop.forAll(windows, key) { (windows, chosen) =>
      val back = windows.minimise(chosen).restore(chosen)
      back.keys == windows.keys && back.placed.map(_.frame) == windows.placed.map(_.frame) &&
      back.placed.filter(_.key == chosen).forall(_.shown == Windows.Shown.Open)
    })

  test("a minimised window is not the uppermost and sits on the task bar"):
    holds(Prop.forAll(windows, key) { (windows, chosen) =>
      val minimised = windows.open(chosen).minimise(chosen)
      !minimised.uppermost.contains(chosen) && minimised.minimised.map(_.key).contains(chosen)
    })

  test("reconciling with the address opens exactly the windows it names, in its order from nothing"):
    holds(Prop.forAll(windows, Gen.listOf(key)) { (windows, wanted) =>
      val reconciled = windows.reconciled(wanted.toVector)
      reconciled.keys.toSet == wanted.toSet &&
      Windows.none(windows.area).reconciled(wanted.toVector).keys == wanted.toVector.distinct &&
      reconciled.reconciled(wanted.toVector) == reconciled
    })

  test("a window opens inside a small area at its minimum size, and a cascade places the next ones apart"):
    val small = Windows.Area(width = Px.of(320), height = Px.of(240))
    val opened = Windows.none(small).open(WindowKey.About)
    assert(opened.placed.forall(placed => inside(placed.frame, small)))
    val wide = Windows.Area(width = Px.of(1440), height = Px.of(900))
    val two = Windows.none(wide).open(WindowKey.About).open(WindowKey.Jobs)
    assertEquals(two.placed.map(_.frame.left).distinct.size, 2)
    assertEquals(two.uppermost, Some(WindowKey.Jobs))

  test("a move or a resize by a pointer follows it from where the gesture started"):
    val wide = Windows.Area(width = Px.of(1440), height = Px.of(900))
    val opened = Windows.none(wide).open(WindowKey.About)
    val start = opened.placed.head.frame
    val from = Desk.Pointer(x = Px.of(100), y = Px.of(100))
    val to = Desk.Pointer(x = Px.of(130), y = Px.of(90))
    val moved = Desk.Gesture(WindowKey.About, Desk.Gesture.Kind.Move, start, from).applied(to)(opened)
    assertEquals(moved.placed.head.frame.left, start.left + Px.of(30))
    assertEquals(moved.placed.head.frame.top, start.top - Px.of(10))
    val shrunk = Desk
      .Gesture(WindowKey.About, Desk.Gesture.Kind.Resize, start, from)
      .applied(Desk.Pointer(x = Px.of(-2000), y = Px.of(-2000)))(opened)
    assertEquals(shrunk.placed.head.frame.width, Windows.Frame.minWidth)
    assertEquals(shrunk.placed.head.frame.height, Windows.Frame.minHeight)

  test("the merge review opens nearly as large as the screen, as master's does, and a source offers its page"):
    val wide = Windows.Area(width = Px.of(1440), height = Px.of(900))
    val merge = Windows.none(wide).open(WindowKey.Merge).placed.head.frame
    assertEquals((merge.width, merge.height, merge.top), (Px.of(1440 * 0.94), Px.of(900 * 0.88), Px.of(30)))
    val about = Windows.none(wide).open(WindowKey.About).placed.head.frame
    assertEquals((about.width, about.height, about.top), (Px.of(780), Px.of(600), Px.of(60)))
    assertEquals(WindowKey.Source(Citekey("smith2001")).page, Some("/source/smith2001"))
    assertEquals(WindowKey.Merge.page, None)
