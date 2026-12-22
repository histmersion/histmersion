package com.histmersion
package web.explore

import api.settings.instance.UiConfig

import com.raquo.laminar.api.L.{div, render, Var}
import munit.FunSuite
import org.scalajs.dom.{document, Event, EventInit, HTMLInputElement}

final class SearchDraftSuite extends FunSuite:
  test("typed text agrees with the filter's words when it reads as them, spaces around it included"):
    assert(SearchDraft.agrees("Bronze ", Filter.words("Bronze")))
    assert(SearchDraft.agrees("  ", None))
    assert(!SearchDraft.agrees("Bronze Age", Filter.words("Bronze")))
    assert(!SearchDraft.agrees("", Filter.words("Bronze")))

  test("both fields of one draft show what is typed, the filter's echo keeps it, and a filter set elsewhere shows"):
    val filter = Var(Filter.none)
    val draft = SearchDraft(filter.signal, change => filter.update(change), Delay.configured(UiConfig.Millis(10000)))
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, div(draft.binders, draft.field(), draft.field()))
    try
      val fields = container.querySelectorAll("input")
      val (bar, drawer) = (fields(0), fields(1)) match
        case (one: HTMLInputElement, other: HTMLInputElement) => (one, other)
        case _                                                => fail("two search fields")
      bar.value = "Bronze "
      val init = new EventInit {}
      init.bubbles = true
      val _ = bar.dispatchEvent(new Event("input", init))
      assertEquals(drawer.value, "Bronze ")
      filter.update(_.searching(Filter.words("Bronze")))
      assertEquals(bar.value, "Bronze ")
      filter.update(_.searching(Filter.words("Iron Age")))
      assertEquals((bar.value, drawer.value), ("Iron Age", "Iron Age"))
      filter.update(_.searching(None))
      assertEquals(bar.value, "")
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)
