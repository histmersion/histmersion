package com.histmersion
package web.pages

import api.settings.{Change, Field, Write}
import kernel.boundary.dom.DomValue

import munit.FunSuite

final class TextWidthSuite extends FunSuite:
  private def stored(width: TextWidth): Option[Field.Value] =
    width.stored
      .map(summon[DomValue[Change.Value]].write)
      .flatMap(text => summon[DomValue[Field.Value]].read(s"\"$text\"").toOption)

  test("every width reads back from the value it stores, the reading width as no value at all"):
    TextWidth.values.foreach(width => assertEquals(TextWidth.of(stored(width)), width))
    assertEquals(TextWidth.Reading.stored, None)

  test("the server's rendering, case and spacing do not matter; an unknown value reads as the reading width"):
    assertEquals(TextWidth.of(Some(Field.Value("wide"))), TextWidth.Wide)
    assertEquals(TextWidth.of(Some(Field.Value(" \"WIDE\" "))), TextWidth.Wide)
    assertEquals(TextWidth.of(Some(Field.Value("\"narrow\""))), TextWidth.Reading)
    assertEquals(TextWidth.of(Some(Field.Value(""))), TextWidth.Reading)
    assertEquals(TextWidth.of(None), TextWidth.Reading)

  test("choosing a width writes the one setting, unsets it for the reading width, and asks no reload"):
    assertEquals(
      TextWidth.write(TextWidth.Wide).changes,
      Vector(Change(Field.Key("histmersion.ui.page-width"), Some(Change.Value("wide"))))
    )
    assertEquals(TextWidth.write(TextWidth.Reading).changes, Vector(Change(TextWidth.key, None)))
    TextWidth.values.foreach { width =>
      val written = TextWidth.write(width)
      assertEquals((written.version, written.reload), (None, Write.Reload(literal = false)))
    }
