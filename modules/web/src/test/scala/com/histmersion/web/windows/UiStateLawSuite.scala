package com.histmersion
package web.windows

import api.automation.worklists.QueueItem
import api.catalogue.events.Event
import api.catalogue.places.Place
import api.data.exchange.Bundle
import api.kernel.time.Year
import api.library.Citekey
import api.library.search.Search
import api.log.LogEvent
import api.research.articles.Slug
import web.activity.LogSelection
import web.explore.{Filter, MapPrefsLawSuite, PointLayers}
import web.explore.results.Sidebar
import web.kernel.route.Hashed
import web.layout.Sheet
import web.library.LibraryPage
import web.research.ListState
import web.shell.Preview

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class UiStateLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val hashed = summon[Hashed[UiState]]

  private val key: Gen[WindowKey] = Gen.oneOf(
    WindowKey.About,
    WindowKey.Jobs,
    WindowKey.Merge,
    WindowKey.Source(Citekey("smith2001")),
    WindowKey.Article(Slug("a b&c")),
    WindowKey.Graph(Citekey("x:y"))
  )

  private val chip: Gen[Filter.Chip] = Gen.oneOf(
    Filter.Chip.Tag(Search.Tag("bronze")),
    Filter.Chip.Author(Search.Author("Cline")),
    Filter.Chip.Place(Search.Place("Ugarit & Emar"))
  )

  private val state: Gen[UiState] =
    for
      keys <- Gen.listOf(key)
      first <- Gen.option(chip)
      second <- Gen.option(chip)
      tab <- Gen.oneOf(Sidebar.Tab.values.toVector)
      from <- Gen.option(Gen.oneOf(Year(-1300L), Year(-1L), Year(1L)))
      prefs <- MapPrefsLawSuite.prefs
      hidden <- Gen.someOf(PointLayers.Kind.values.toVector)
      shelf <- Gen.oneOf(LibraryPage.Shelf.values.toVector)
      item <- Gen.option(key)
      done <- Gen.someOf(ListState.Kind.values.toVector)
      query <- Gen.alphaNumStr
      trace <- Gen.option(Gen.oneOf("a trace", "trace&source"))
      sheet <- Gen.oneOf(Sheet.values.toVector)
    yield UiState.none
      .sheeted(_ => sheet)
      .showing(keys.toVector)
      .choosing(tab)
      .filtered(filter =>
        Vector(first, second).flatten
          .map(added => (shown: Filter) => shown.adding(added))
          .reduceOption(_ andThen _)
          .fold(filter)(_(filter))
          .during(start = from, end = None)
      )
      .mapped(_ => prefs)
      .layered(_ => PointLayers(hidden = hidden.toSet, filters = Map.empty))
      .catalogued(_.shelved(shelf).choosing(item))
      .listing(_ => ListState(done.toSet, None, Some(QueueItem.Id(42)), ListState.Query.read(query)))
      .logging(
        LogSelection(
          trace = trace.flatMap(LogSelection.entry[LogEvent.Trace]),
          job = None,
          source = None,
          problem = None
        )
      )

  test("research and activity edits preserve Library, Explore and window state"):
    holds(Prop.forAll(state) { original =>
      val lists = original.listing(_.searching(ListState.Query.read("bronze & iron")))
      val edits = Vector(
        original.showing(Vector(WindowKey.Goals)),
        original.filtered(_.cleared),
        original.choosing(Sidebar.Tab.Places),
        original.mapped(identity),
        original.layered(identity),
        original.catalogued(_.shelved(LibraryPage.Shelf.Bookmarks))
      )
      lists.library == original.library && lists.map == original.map && lists.layers == original.layers &&
      lists.filter == original.filter && lists.tab == original.tab && lists.open == original.open &&
      lists.log == original.log &&
      edits.forall(shown => shown.lists == original.lists && shown.log == original.log) &&
      original.logging(LogSelection.none).logging(original.log) == original
    })

  test("the results sheet reads back from the address, written only when it is not peeking"):
    holds(Prop.forAll(state) { state =>
      val written = hashed.entries(state)
      hashed.state(Hashed.entries(Hashed.fragment(written))).sheet == state.sheet &&
      written.exists(_.key == "sheet") == (state.sheet != Sheet.Peek) &&
      state.sheeted(_.raised).filter == state.filter && state.sheeted(_.next).open == state.open
    })
    assertEquals(hashed.state(Hashed.entries("#sheet=tall")).sheet, Sheet.Peek)
    assertEquals(hashed.state(Hashed.entries("#sheet=full")).sheet, Sheet.Full)

  test("Library and Explore edits preserve each other's state"):
    holds(Prop.forAll(state) { original =>
      val library = original.catalogued(_.shelved(LibraryPage.Shelf.Bookmarks))
      val explore = original.filtered(_.cleared).choosing(Sidebar.Tab.Places)
      library.filter == original.filter && library.map == original.map && library.layers == original.layers &&
      library.open == original.open && explore.library == original.library
    })

  test("the open windows read back from the address, in order, each once"):
    holds(Prop.forAll(state) { state =>
      val fragment = Hashed.fragment(hashed.entries(state))
      hashed.state(Hashed.entries(fragment)) == state.showing(state.open)
    })

  test("the filter and the results tab share the address with the windows and read back unchanged"):
    holds(Prop.forAll(state) { state =>
      val read = hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(state))))
      read.filter == state.filter && read.tab == state.tab
    })

  test("a card shown in the results and a merge's bundle survive a reload, and choosing a card picks its tab"):
    val items = Vector(
      Preview.Item.Source(Citekey("smith 2001/x")),
      Preview.Item.Article(Slug("a b&c")),
      Preview.Item.Place(Place.Id("pleiades:1")),
      Preview.Item.Event(Event.Id("ev/9"))
    )
    items.foreach { item =>
      assertEquals(Preview.Item.of(item.address), Some(item))
      val shown = UiState.none.presenting(item)
      assertEquals(hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(shown)))), shown)
      assertEquals(shown.tab, Sidebar.Tab.presenting(item))
      assertEquals(shown.sheet, Sheet.Half)
      assertEquals(shown.unpresented.detail, None)
    }
    val merging = UiState.none.merging(Some(Bundle.Digest("ab12")))
    assertEquals(hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(merging)))), merging)
    assertEquals(hashed.state(Hashed.entries("#bundle=&detail=%2Fnowhere%2Fx")), UiState.none)

  test("entries that name no window, and other keys, are dropped"):
    assertEquals(
      hashed.state(Hashed.entries("#open=about&open=nothing&zzz=x&open=source%3Asmith2001&open=about&tab=maps")),
      UiState.none.showing(Vector(WindowKey.About, WindowKey.Source(Citekey("smith2001"))))
    )
