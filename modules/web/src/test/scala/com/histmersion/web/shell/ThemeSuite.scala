package com.histmersion
package web.shell

import api.settings.{Change, Field, Write}
import kernel.boundary.dom.DomValue

import munit.FunSuite
import org.scalajs.dom.document

final class ThemeSuite extends FunSuite:
  private def stored(theme: Theme): Option[Field.Value] =
    theme.stored
      .map(summon[DomValue[Change.Value]].write)
      .flatMap(text => summon[DomValue[Field.Value]].read(s"\"$text\"").toOption)

  test("every theme reads back from the value it stores, the system's as no value at all"):
    Theme.values.foreach(theme => assertEquals(Theme.of(stored(theme)), theme))
    assertEquals(Theme.System.stored, None)

  test("an unknown or missing value follows the system; case and quoting do not matter"):
    assertEquals(Theme.of(Some(Field.Value(" \"DARK\" "))), Theme.Dark)
    assertEquals(Theme.of(Some(Field.Value("\"sepia\""))), Theme.System)
    assertEquals(Theme.of(None), Theme.System)

  test("the button cycles through every theme and comes back in three clicks"):
    Theme.values.foreach(theme => assertEquals(theme.next.next.next, theme))
    assertEquals(Theme.values.map(_.next).toSet, Theme.values.toSet)

  test("choosing a theme writes the one setting, unsets it for the system's, and applies it at once"):
    assertEquals(
      Theme.write(Theme.Dark).changes,
      Vector(Change(Field.Key("histmersion.ui.theme"), Some(Change.Value("dark"))))
    )
    assertEquals(Theme.write(Theme.System).changes, Vector(Change(Theme.key, None)))
    Theme.values.foreach(theme => assertEquals(Theme.write(theme).reload, Write.Reload(literal = true)))

  test("the page starts from the theme the server wrote into its root, so a reload does not flash the system's"):
    val root = document.documentElement
    try
      Theme.values.foreach { theme =>
        Theme.shown(theme)
        assertEquals(Theme.served(), theme)
      }
      root.setAttribute(Theme.attribute, "{{theme}}")
      assertEquals(Theme.served(), Theme.System)
      root.removeAttribute(Theme.attribute)
      assertEquals(Theme.served(), Theme.System)
    finally root.removeAttribute(Theme.attribute)

  test("the page's root names the chosen theme, which the stylesheet's theme blocks select on"):
    Theme.values.foreach { theme =>
      Theme.shown(theme)
      assertEquals(Option(document.documentElement.getAttribute(Theme.attribute)), Some(theme.chosen.toString))
    }
    assertEquals(Theme.values.map(_.chosen.toString).toSet, Set("system", "light", "dark"))
