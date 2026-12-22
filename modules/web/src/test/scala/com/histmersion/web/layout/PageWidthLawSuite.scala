package com.histmersion
package web.layout

import api.kernel.style.Class

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class PageWidthLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private def span(pixels: Int): PageWidth.Span = PageWidth.Span.measured(pixels)

  private def screen(width: Int, height: Int, pointer: PageWidth.Pointer): PageWidth.Screen =
    PageWidth.Screen(width = span(width), height = span(height), pointer = pointer)

  private val configured = PageWidth.Limits(phoneWidth = span(760), phoneHeight = span(500), tabletWidth = span(1366))

  private val pixels: Gen[Int] = Gen.choose(1, 4000)

  private val limits: Gen[PageWidth.Limits] =
    for
      phone <- Gen.choose(1, 2000)
      height <- Gen.choose(1, 2000)
      tablet <- Gen.oneOf(Gen.const(0), Gen.choose(1, 3000))
    yield PageWidth.Limits(phoneWidth = span(phone), phoneHeight = span(height), tabletWidth = span(tablet))

  private val pointer: Gen[PageWidth.Pointer] = Gen.oneOf(PageWidth.Pointer.values.toVector)

  private def rank(width: PageWidth): Int = width.ordinal

  test("the configured phone, tablet and wide widths, inclusive at each limit"):
    def at(width: Int, height: Int, pointer: PageWidth.Pointer): PageWidth =
      screen(width = width, height = height, pointer = pointer).laidOut(configured)
    assertEquals(at(width = 390, height = 844, pointer = PageWidth.Pointer.Coarse), PageWidth.Phone)
    assertEquals(at(width = 760, height = 900, pointer = PageWidth.Pointer.Fine), PageWidth.Phone)
    assertEquals(at(width = 761, height = 900, pointer = PageWidth.Pointer.Fine), PageWidth.Tablet)
    assertEquals(at(width = 820, height = 1180, pointer = PageWidth.Pointer.Coarse), PageWidth.Tablet)
    assertEquals(at(width = 1366, height = 1024, pointer = PageWidth.Pointer.Coarse), PageWidth.Tablet)
    assertEquals(at(width = 1367, height = 900, pointer = PageWidth.Pointer.Fine), PageWidth.Wide)
    assertEquals(at(width = 1440, height = 900, pointer = PageWidth.Pointer.Fine), PageWidth.Wide)

  test("a phone held sideways is a phone only with a coarse pointer"):
    def at(pointer: PageWidth.Pointer): PageWidth =
      screen(width = 844, height = 390, pointer = pointer).laidOut(configured)
    assertEquals(at(PageWidth.Pointer.Coarse), PageWidth.Phone)
    assertEquals(at(PageWidth.Pointer.Fine), PageWidth.Tablet)

  test("a wider screen is never laid out narrower"):
    holds(Prop.forAll(limits, pixels, pixels, pixels, pointer) { (bounds, narrower, extra, height, held) =>
      val small = screen(width = narrower, height = height, pointer = held).laidOut(bounds)
      val large = screen(width = narrower + extra, height = height, pointer = held).laidOut(bounds)
      rank(large) >= rank(small)
    })

  test("with a fine pointer the height never decides"):
    holds(Prop.forAll(limits, pixels, pixels, pixels) { (bounds, width, one, other) =>
      screen(width = width, height = one, pointer = PageWidth.Pointer.Fine).laidOut(bounds) ==
        screen(width = width, height = other, pointer = PageWidth.Pointer.Fine).laidOut(bounds)
    })

  test("a coarse pointer is never laid out wider than a fine one"):
    holds(Prop.forAll(limits, pixels, pixels) { (bounds, width, height) =>
      rank(screen(width = width, height = height, pointer = PageWidth.Pointer.Coarse).laidOut(bounds)) <=
        rank(screen(width = width, height = height, pointer = PageWidth.Pointer.Fine).laidOut(bounds))
    })

  test("a tablet limit of 0 leaves no tablet layout"):
    holds(Prop.forAll(limits, pixels, pixels, pointer) { (bounds, width, height, held) =>
      val none =
        PageWidth.Limits(phoneWidth = bounds.phoneWidth, phoneHeight = bounds.phoneHeight, tabletWidth = span(0))
      screen(width = width, height = height, pointer = held).laidOut(none) != PageWidth.Tablet
    })

  test("before the settings arrive the page is laid out wide"):
    assertEquals(
      PageWidth.of(screen(width = 390, height = 844, pointer = PageWidth.Pointer.Coarse), None),
      PageWidth.Wide
    )

  test("narrow layouts carry the narrow class and their own; the wide one carries none"):
    assertEquals(PageWidth.Phone.classes, Seq(Class.IsNarrow, Class.IsPhone))
    assertEquals(PageWidth.Tablet.classes, Seq(Class.IsNarrow, Class.IsTablet))
    assertEquals(PageWidth.Wide.classes, Seq.empty)
    PageWidth.values.foreach(width => assertEquals(width.narrow, width.classes.contains(Class.IsNarrow)))
