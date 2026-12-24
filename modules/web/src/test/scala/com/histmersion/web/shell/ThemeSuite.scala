package com.histmersion
package web.shell

import api.settings.{Change, Field, Write}
import kernel.boundary.dom.DomValue

import munit.FunSuite
import org.scalajs.dom.{document, CSSMediaRule, CSSStyleSheet, HTMLStyleElement}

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

  test("choosing a theme writes the one setting, unsets it for the system's, and asks no reload"):
    assertEquals(
      Theme.write(Theme.Dark).changes,
      Vector(Change(Field.Key("histmersion.ui.theme"), Some(Change.Value("dark"))))
    )
    assertEquals(Theme.write(Theme.System).changes, Vector(Change(Theme.key, None)))
    Theme.values.foreach(theme => assertEquals(Theme.write(theme).reload, Write.Reload(literal = false)))

  test("the theme points the stylesheet's dark blocks at the system, always or never, and only them"):
    val style = document.createElement("style") match
      case element: HTMLStyleElement => element
      case _                         => fail("no style element")
    style.textContent =
      ":root { --surface: #fff; } @media (prefers-color-scheme: dark) { :root { --surface: #000; } } " +
        "@media (max-width: 500px) { :root { --gap: 1px; } }"
    val _ = document.head.appendChild(style)
    try
      def media: Vector[String] = style.sheet match
        case sheet: CSSStyleSheet =>
          (0 until sheet.cssRules.length).toVector.collect(Function.unlift { at =>
            sheet.cssRules(at) match
              case rule: CSSMediaRule => Some(Theme.normalisedMedia(rule.media.mediaText))
              case _                  => None
          })
        case _ => Vector.empty
      Theme.shown(Theme.Dark)
      assertEquals(media, Vector("all", "(max-width:500px)"))
      Theme.shown(Theme.Light)
      assertEquals(media, Vector("notall", "(max-width:500px)"))
      Theme.shown(Theme.Light)
      assertEquals(media, Vector("notall", "(max-width:500px)"))
      Theme.shown(Theme.System)
      assertEquals(media, Vector(Theme.normalisedMedia(Theme.darkQuery), "(max-width:500px)"))
    finally style.remove()
