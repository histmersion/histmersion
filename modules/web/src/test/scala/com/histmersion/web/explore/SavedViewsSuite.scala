package com.histmersion
package web.explore

import api.kernel.time.Year
import api.personal.Bookmark

import munit.FunSuite

final class SavedViewsSuite extends FunSuite:
  test("a view is named after its words and its period, as master names it"):
    assertEquals(
      SavedViews.suggestedName(Some(" walls "), from = Some(Year(-1500L)), to = Some(Year(-1200L))),
      "“walls”, 1500 BCE–1200 BCE"
    )
    assertEquals(SavedViews.suggestedName(None, from = Some(Year(-500L)), to = Some(Year(-500L))), "500 BCE")
    assertEquals(SavedViews.suggestedName(Some("gates"), from = None, to = None), "“gates”")

  test("a view with neither words nor period is My view"):
    assertEquals(SavedViews.suggestedName(Some("  "), from = None, to = None), SavedViews.unnamed)

  test("a saved view's name is trimmed and a blank one saves nothing"):
    assertEquals(SavedViews.label("  Hittite roads "), Some(Bookmark.Label("Hittite roads")))
    assertEquals(SavedViews.label(" "), None)
