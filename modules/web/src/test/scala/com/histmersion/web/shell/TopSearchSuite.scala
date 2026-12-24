package com.histmersion
package web.shell

import munit.FunSuite
import org.scalajs.dom.{document, KeyboardEvent, KeyboardEventInit}

final class TopSearchSuite extends FunSuite:
  private def pressed(key: String, ctrl: Boolean = false): KeyboardEvent =
    val init = new KeyboardEventInit {}
    init.key = key
    init.ctrlKey = ctrl
    new KeyboardEvent("keydown", init)

  test("Enter stays on a page that lists results and jumps to the Library's sources from any other"):
    val every = Vector(Route.Explore, Route.Setup) ++ Route.Tab.values.toVector.flatMap(_.sections)
    every.foreach { route =>
      val jumped = TopSearch.jump(route)
      assertEquals(jumped.isEmpty, TopSearch.showsResults(route), route.toString)
      jumped.foreach(target => assert(TopSearch.showsResults(target), target.toString))
    }
    assertEquals(TopSearch.jump(Route.Settings(SettingsSection.General)), Some(Route.Library(LibrarySection.Sources)))
    assertEquals(TopSearch.jump(Route.Library(LibrarySection.Articles)), None)

  test("a bare slash outside a field summons the search; a modified one or one typed into a field does not"):
    assert(TopSearch.summons(pressed("/")))
    assert(!TopSearch.summons(pressed("/", ctrl = true)))
    assert(!TopSearch.summons(pressed("n")))
    val field = document.createElement("input")
    val _ = document.body.appendChild(field)
    try
      var summoned = false
      field.addEventListener[KeyboardEvent]("keydown", event => summoned = TopSearch.summons(event))
      val _ = field.dispatchEvent(pressed("/"))
      assert(!summoned)
    finally field.remove()
