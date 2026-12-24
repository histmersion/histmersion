package com.histmersion
package web.explore.results

import api.kernel.style.Class
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}
import org.scalajs.dom.{document, HTMLElement, KeyboardEvent, KeyboardEventInit}

final class ResultsKeysSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private def pressed(key: String): KeyboardEvent =
    val init = new KeyboardEventInit {}
    init.key = key
    init.bubbles = true
    init.cancelable = true
    new KeyboardEvent("keydown", init)

  test("arrows move one row and stop at the ends; Home and End jump; a list without rows has no focus"):
    holds(Prop.forAll(Gen.choose(1, 50), Gen.choose(0, 49)) { (size, at) =>
      val current = Some(at.min(size - 1))
      val down = Sidebar.stepped(current, size, "ArrowDown").get
      val up = Sidebar.stepped(current, size, "ArrowUp").get
      down >= 0 && down < size && up >= 0 && up < size && (down - current.get).abs <= 1 &&
      (current.get - up).abs <= 1 && Sidebar.stepped(current, size, "Home").contains(0) &&
      Sidebar.stepped(current, size, "End").contains(size - 1)
    })
    assertEquals(Sidebar.stepped(None, 3, "ArrowDown"), Some(0))
    assertEquals(Sidebar.stepped(Some(2), 3, "ArrowDown"), Some(2))
    assertEquals(Sidebar.stepped(Some(1), 0, "ArrowDown"), None)
    assertEquals(Sidebar.stepped(Some(1), 3, "x"), None)

  test("right unfolds a folded group, left folds an unfolded one, and nothing else changes it"):
    assertEquals(Sidebar.unfolding("ArrowRight", open = false), Some(true))
    assertEquals(Sidebar.unfolding("ArrowLeft", open = true), Some(false))
    assertEquals(Sidebar.unfolding("ArrowRight", open = true), None)
    assertEquals(Sidebar.unfolding("ArrowLeft", open = false), None)
    assertEquals(Sidebar.unfolding("Enter", open = false), None)

  test("toggling a group twice leaves the kept groups as they were"):
    holds(Prop.forAll(Gen.containerOf[Set, Int](Gen.choose(0, 9)), Gen.choose(0, 9)) { (held, key) =>
      Sidebar.toggled(key)(Sidebar.toggled(key)(held)) == held && Sidebar.toggled(key)(held).contains(key) != held
        .contains(key)
    })

  test("Enter and Space activate a row, other keys do not"):
    assert(Sidebar.activates("Enter"))
    assert(Sidebar.activates(" "))
    assert(!Sidebar.activates("ArrowDown"))

  test("the arrows walk the shown rows, skipping folded ones, from the focused row or the list itself"):
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val rows = Vector("first", "folded", "second", "third")
    val root = render(
      container,
      div(
        tabIndex := 0,
        Sidebar.roving(s".${Class.Hit.name}"),
        rows.map(name =>
          div(
            Classes.of(Class.Hit),
            Classes.when(Val(name == "folded"), Class.IsHidden),
            tabIndex := 0,
            idAttr := s"row-$name",
            name
          )
        )
      )
    )
    try
      def focused: String = Option(document.activeElement).fold("")(_.id)
      def press(key: String): Unit =
        val _ = document.activeElement.dispatchEvent(pressed(key))
      document.getElementById("row-first") match
        case row: HTMLElement => row.focus()
        case _                => fail("no first row")
      press("ArrowDown")
      assertEquals(focused, "row-second")
      press("ArrowDown")
      press("ArrowDown")
      assertEquals(focused, "row-third")
      press("Home")
      assertEquals(focused, "row-first")
      press("End")
      assertEquals(focused, "row-third")
      press("ArrowUp")
      assertEquals(focused, "row-second")
    finally
      val _ = root.unmount()
      container.remove()
