package com.histmersion
package web.explore

import api.catalogue.places.{Place, PlacesOperations}
import api.kernel.time.Year
import api.library.search.Search
import api.samples.catalogue.CatalogueSamples
import web.activity.ActivitySuite
import web.kernel.route.Hashed
import web.windows.UiState

import munit.FunSuite

final class PlacePickerSuite extends FunSuite:
  private val config = ActivitySuite.config
  private val knossos = Filter.Chip.Gazetteer(Place.Id("pleiades:589796"))

  test("the gazetteer is asked only once the configured letters are typed, for as many places as a menu lists"):
    assertEquals(PlacePicker.asked("Kn", Filter.none, config), None)
    assertEquals(PlacePicker.asked("   ", Filter.none, config), None)
    assertEquals(
      PlacePicker.asked(" Kno ", Filter.none, config),
      Some((Some(PlacesOperations.Query("Kno")), None, Some(PlacesOperations.Limit(5))))
    )

  test("the suggestions end in master's text row, which Enter takes when nothing is highlighted"):
    val hit = CatalogueSamples.placeHit
    val offers = PlacePicker.offers(Vector(hit), " anatol ")
    assertEquals(offers, Vector(PlacePicker.Offer.Hit(hit), PlacePicker.Offer.Text(Search.Place("anatol"))))
    assertEquals(PlacePicker.offers(Vector.empty, "   "), Vector.empty)
    assertEquals(PlacePicker.entered(offers, highlighted = Some(0), text = "anatol"), Some(PlacePicker.Offer.Hit(hit)))
    assertEquals(
      PlacePicker.entered(offers, highlighted = None, text = "anatol"),
      Some(PlacePicker.Offer.Text(Search.Place("anatol")))
    )
    assertEquals(PlacePicker.Offer.Text(Search.Place("anatol")).chip, Filter.Chip.Place(Search.Place("anatol")))
    assertEquals(PlacePicker.Offer.Hit(hit).chip, Filter.Chip.Gazetteer(hit.id))
    assert(!PlacePicker.contested(hit))

  test("the map outlines the chosen gazetteer places in the order they were chosen"):
    val chosen = Filter.none.adding(knossos).adding(Filter.Chip.Place(Search.Place("Crete")))
    assertEquals(ExplorePage.Shown.gazetteers(chosen), Vector(Place.Id("pleiades:589796")))
    assertEquals(ExplorePage.Shown.drawn(Vector(Place.Id("pleiades:589796")), Map.empty), Vector.empty)

  test("a chosen period reads the gazetteer at its middle; no period reads it timeless"):
    val dated = Filter.none.during(start = Some(Year(-1600L)), end = Some(Year(-1400L)))
    assertEquals(PlacePicker.asked("Knossos", dated, config).flatMap(_._2), Some(Year(-1500L)))
    assertEquals(PlacePicker.asked("Knossos", Filter.none, config).flatMap(_._2), None)

  test("a picked place travels in the address as placeId and is searched by its gazetteer id"):
    val state = UiState.none.filtered(_.adding(knossos))
    val entries = summon[Hashed[UiState]].entries(state)
    assert(entries.contains(Hashed.Entry(key = "placeId", text = "pleiades:589796")))
    assertEquals(summon[Hashed[UiState]].state(entries).filter.chips, Vector(knossos))
    assertEquals(state.filter.asked(limit = None, offset = None).place, List(Search.Place("pleiades:589796")))

  test("a named place and a gazetteer place are both searched; other chips name no place"):
    val named = Filter.Chip.Place(Search.Place("Crete"))
    val filter = Filter.none.adding(named).adding(knossos).adding(Filter.Chip.Tag(Search.Tag("palace")))
    assertEquals(
      filter.asked(limit = None, offset = None).place,
      List(Search.Place("Crete"), Search.Place("pleiades:589796"))
    )
    assertEquals(Filter.Chip.Tag(Search.Tag("palace")).where, None)

  test("the facet menu offers every field but the gazetteer, which has its own picker, and the goal"):
    assertEquals(
      Filter.Chip.Field.facetted.toSet,
      Filter.Chip.Field.values.toSet - Filter.Chip.Field.Gazetteers - Filter.Chip.Field.Goals
    )

  test("a goal chip narrows the source search to the goal, the last one chosen winning"):
    val goal = Filter.Chip.Field.Goals.chip("bronze-age-trade").toVector
    val filter = Filter.none.adding(goal.head)
    assertEquals(filter.asked(limit = None, offset = None).goal, Some(Search.Goal("bronze-age-trade")))
    assertEquals(Filter.none.asked(limit = None, offset = None).goal, None)
    assertEquals(goal.head.where, None)
    assertEquals(Filter.Chip.Field.keyed("goal"), Some(Filter.Chip.Field.Goals))
