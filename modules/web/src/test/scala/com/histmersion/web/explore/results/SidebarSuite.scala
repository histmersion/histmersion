package com.histmersion
package web.explore.results

import api.catalogue.events.EventsOperations
import api.catalogue.places.Place
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.Citekey
import api.library.findings.Finding
import api.library.search.{Facet, Histogram, Search}
import api.library.sources.Source
import api.media.pictures.Picture
import api.research.articles.Review
import api.settings.instance.UiConfig
import web.explore.{ChipField, Filter}
import web.kernel.request.Loaded
import web.layout.Sheet
import web.windows.Px

import munit.FunSuite

final class SidebarSuite extends FunSuite:
  private val bronze = Filter.Chip.Tag(Search.Tag("bronze"))
  private val ugarit = Filter.Chip.Place(Search.Place("ugarit"))

  test("the results carry their sheet's height, and the dragging state only while a finger pulls them"):
    assertEquals(Sidebar.sheetClasses(Sheet.Peek, None), Seq(Class.SheetPeek))
    assertEquals(Sidebar.sheetClasses(Sheet.Full, Some(Px.of(300))), Seq(Class.SheetFull, Class.IsDragging))
    Sheet.values.foreach(shown => assertEquals(Sidebar.sheetClasses(shown, None), Seq(shown.look)))

  test("the title filter keeps what was typed, trimmed, and clears on blank text"):
    assertEquals(Sidebar.titlePart("  bronze age "), Some(Search.TitlePart("bronze age")))
    assertEquals(Sidebar.titlePart("   "), None)
    assertEquals(Sidebar.titlePart(""), None)
    val titled = Filter.none.titled(Sidebar.titlePart("walls"))
    assertEquals(titled.asked(limit = None, offset = None).title, Some(Search.TitlePart("walls")))

  test("a time group narrows the period; a region group adds its place"):
    val period = Histogram.Node.years(
      start = Year(-1200L),
      end = Year(-1101L),
      count = Histogram.Count(3),
      overlap = Histogram.Count(0),
      children = Vector.empty,
      samples = Vector.empty
    )
    val narrowed = Sidebar.drilled(period)(Filter.none)
    assertEquals((narrowed.from, narrowed.to), (Some(Year(-1200L)), Some(Year(-1101L))))
    val region = Histogram.Node(
      label = Histogram.Node.Label("Levant"),
      key = Histogram.Node.Key("levant"),
      kind = Histogram.Node.Kind.region,
      start = None,
      end = None,
      placeId = Some(Histogram.Node.PlaceId("pleiades:1")),
      count = Histogram.Count(2),
      overlap = Histogram.Count(0),
      contested = Facet.Contested.settled,
      alsoUnder = Vector.empty,
      children = Vector.empty,
      samples = Vector.empty
    )
    assertEquals(Sidebar.drilled(region)(Filter.none).chips, Vector(Filter.Chip.Gazetteer(Place.Id("pleiades:1"))))

  test("the events tab asks with the same words, tags, places, period and box"):
    val box = Filter.Box(
      west = Finding.Degrees(30.0),
      south = Finding.Degrees(31.0),
      east = Finding.Degrees(36.0),
      north = Finding.Degrees(37.5)
    )
    val shown = Filter.none
      .searching(Filter.words("sea peoples"))
      .adding(bronze)
      .adding(ugarit)
      .during(start = Some(Year(-1300L)), end = Some(Year(-1100L)))
      .framed(Some(box))
      .scoped(Filter.Scope.InView)
    val asked = Sidebar.eventsAsked(shown, limit = None, offset = None)
    assertEquals(asked._1, Some(EventsOperations.Q("sea peoples")))
    assertEquals(asked._2, Vector(EventsOperations.Tags("bronze")))
    assertEquals(asked._3, Vector(EventsOperations.Places("ugarit")))
    assertEquals((asked._4, asked._5), (Some(Year(-1300L)), Some(Year(-1100L))))
    assertEquals(asked._15, Some(EventsOperations.Area("30,31,36,37.5")))
    assertEquals(Sidebar.eventsAsked(shown.scoped(Filter.Scope.Anywhere), limit = None, offset = None)._15, None)
    assertEquals(asked._8, None)
    val titled = shown.titled(Some(Search.TitlePart("bronze")))
    assertEquals(Sidebar.eventsAsked(titled, limit = None, offset = None)._8, Some(EventsOperations.Title("bronze")))
    assertEquals(Sidebar.picturesAsked(shown)._6, None)
    assertEquals(Sidebar.picturesAsked(titled)._6, Some(Picture.Title("bronze")))
    assertEquals(Sidebar.picturesAsked(titled)._5, Some(Picture.Words("sea peoples")))

  test("a source's row names it by its DOI, else its citekey, and says year · status · period"):
    def listedWith(doi: Option[Source.Doi]) = Search.Listed(
      citekey = Citekey("cline2014"),
      title = Source.Title("1177 B.C."),
      year = Some(Year(2014L)),
      status = Source.Status.Current,
      topics = Vector.empty,
      regions = Vector.empty,
      periodStart = Some(Year(-1300L)),
      periodEnd = Some(Year(-1100L)),
      summary = None,
      snippet = None,
      matchedHeading = None,
      doi = doi,
      authors = Vector.empty
    )
    val listed = listedWith(None)
    assertEquals(Sidebar.idLabel(listed), "cline2014")
    assertEquals(Sidebar.idLabel(listedWith(Some(Source.Doi(" 10.1/x ")))), "10.1/x")
    assertEquals(Sidebar.meta(listed), "2014 · current · 1300 BCE–1100 BCE")
    assert(Sidebar.aboutPeriod("Period overlaps the span"))
    assert(!Sidebar.aboutPeriod("matches the words"))

  test("the results tab is read from its key and falls back to Sources"):
    assertEquals(Sidebar.Tab.values.toVector.flatMap(tab => Sidebar.Tab.keyed(tab.key)), Sidebar.Tab.values.toVector)
    assertEquals(Sidebar.Tab.keyed("maps"), None)

  test("dragging the edge to the left widens the results, never below nothing"):
    val drag = Sidebar.Drag(start = Px.of(800.0), width = Px.of(380.0))
    assertEquals(drag.to(Px.of(700.0)), Px.of(480.0))
    assertEquals(drag.to(Px.of(2000.0)), Px.of(0.0))

  test("the resizer's keys widen and narrow by a step, a bigger one with Shift, within the reach"):
    val reach = Sidebar.Reach(least = Px.of(240), most = Px.of(600), step = Px.of(16), bigStep = Px.of(64))
    assertEquals(reach.keyed(Px.of(380), "ArrowLeft", shifted = false), Some(Px.of(396)))
    assertEquals(reach.keyed(Px.of(380), "ArrowRight", shifted = true), Some(Px.of(316)))
    assertEquals(reach.keyed(Px.of(590), "ArrowLeft", shifted = true), Some(Px.of(600)))
    assertEquals(reach.keyed(Px.of(250), "ArrowRight", shifted = false), Some(Px.of(240)))
    assertEquals(reach.keyed(Px.of(380), "Home", shifted = false), Some(Px.of(240)))
    assertEquals(reach.keyed(Px.of(380), "End", shifted = false), Some(Px.of(600)))
    assertEquals(reach.keyed(Px.of(380), "a", shifted = false), None)

  test("the places tab searches only from three letters on"):
    val least = UiConfig.Letters(3)
    assertEquals(Sidebar.placesQuery(Filter.none, least), None)
    assertEquals(Sidebar.placesQuery(Filter.none.searching(Filter.words("sa")), least), None)
    assert(Sidebar.placesQuery(Filter.none.searching(Filter.words("san")), least).isDefined)
    assert(Sidebar.placesQuery(Filter.none.searching(Filter.words("s")), UiConfig.Letters(1)).isDefined)

  test("the suggestion highlight cycles both ways and is empty without suggestions"):
    assertEquals(ChipField.moved(None, 3, ChipField.Step.Forward), Some(0))
    assertEquals(ChipField.moved(Some(2), 3, ChipField.Step.Forward), Some(0))
    assertEquals(ChipField.moved(None, 3, ChipField.Step.Back), Some(2))
    assertEquals(ChipField.moved(Some(0), 3, ChipField.Step.Back), Some(2))
    assertEquals(ChipField.moved(Some(1), 0, ChipField.Step.Forward), None)

  test("an article's summary loses its Markdown and is clipped as master's"):
    assertEquals(Sidebar.summaryLine("## The **walls** of [[ugarit|Ugarit]]\nfell"), "The walls of Ugarit fell")
    val long = "word " * 60
    assert(Sidebar.summaryLine(long).length <= Sidebar.summaryShown + 1)
    assert(Sidebar.summaryLine(long).endsWith("…"))

  test("every review state has its badge's look"):
    assertEquals(Sidebar.reviewLook(Review.State.Passed), Class.StatePassed)
    assertEquals(Sidebar.reviewLook(Review.State.MajorsOpen), Class.StateMajorsOpen)
    assertEquals(Sidebar.capitalised("in review"), "In review")

  test("the count line keeps the known count while the next page loads, and says why it failed otherwise"):
    val tally = Some(Tally(shown = 20, total = 40, noun = Tally.Noun.Source))
    assertEquals(Sidebar.tallied[Int](Loaded.Ready(1), tally, ""), "showing 1–20 of 40 sources")
    assertEquals(Sidebar.tallied[Int](Loaded.Idle, None, ""), "")
