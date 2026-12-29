package com.histmersion
package domain.library.search

import domain.catalogue.events.Event
import domain.catalogue.places.Place
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.Source

import munit.FunSuite

final class EventSourcesSuite extends FunSuite:
  private def sources: EventSources =
    EventSources(goal =>
      Right(if goal == Filter.Goal("zz-watch") then Vector(Citekey("zz_b"), Citekey("zz_a"), Citekey("zz_b"))
      else Vector.empty)
    )

  test("an event filter with no source facet asks for no sources"):
    assertEquals(
      sources.asked(Event.Query.Filter(title = Some(Event.Query.Filter.Title("eruption"))), Place.Scope.empty),
      Right(None)
    )
    assertEquals(sources.asked(Event.Query.Filter(from = Some(Year(-1600L))), Place.Scope.empty), Right(None))

  test("every source facet of an event filter reaches the library filter"):
    val asked = Event.Query.Filter(
      q = Some(Event.Query.Filter.Q(" storm ")),
      tags = Vector(Event.Query.Filter.Tags("bronze, tin")),
      authors = Vector(Event.Query.Filter.Author("Renfrew")),
      topics = Vector(Event.Query.Filter.Topic("trade")),
      statuses = Vector(Event.Query.Filter.Status("Current, contested")),
      published = Event.Query.Filter.Published(from = Some(Year(1990L)), to = Some(Year(2000L))),
      box = Event.Query.Area.parse(Event.Query.Area.Raw("20,30,30,40")),
      goal = Some(Event.Query.Filter.Goal("zz-watch")),
      title = Some(Event.Query.Filter.Title("not a source facet")),
      from = Some(Year(-1600L))
    )
    val filter = EventSources.filterOf(asked)
    assertEquals(filter.map(_.words), Right(Some(Filter.Words("storm"))))
    assertEquals(filter.map(_.tags), Right(Vector(Filter.Tag("bronze"), Filter.Tag("tin"))))
    assertEquals(filter.map(_.authors), Right(Vector(Filter.AuthorPart("Renfrew"))))
    assertEquals(filter.map(_.topics), Right(Vector(Filter.Topic("trade"))))
    assertEquals(filter.map(_.statuses.toSet), Right(Set(Source.Status.Current, Source.Status.Contested)))
    assertEquals(filter.map(_.years), Right(Filter.Bounds(lower = Some(Year(1990L)), upper = Some(Year(2000L)))))
    assertEquals(
      filter.map(_.box),
      Right(
        Some(Filter.Box(west = Longitude(20.0), south = Latitude(30.0), east = Longitude(30.0), north = Latitude(40.0)))
      )
    )
    assertEquals(filter.map(_.goal), Right(Some(Filter.Goal("zz-watch"))))
    assertEquals(filter.map(_.title), Right(None))
    assertEquals(filter.map(_.span), Right(Filter.Bounds.open))
    assertEquals(
      sources.asked(asked, Place.Scope.empty).map(_.map(_.scope.linked)),
      Right(Some(Search.Linked.Only(Vector(Citekey("zz_a"), Citekey("zz_b")))))
    )

  test("an unknown status and a box off the globe are refused"):
    assert(EventSources.filterOf(Event.Query.Filter(statuses = Vector(Event.Query.Filter.Status("forgotten")))).isLeft)
    assert(
      EventSources.filterOf(Event.Query.Filter(box = Event.Query.Area.parse(Event.Query.Area.Raw("0,0,200,10")))).isLeft
    )

  test("a place reached through the gazetteer keeps its ids; a named place its named ids; a bare word neither"):
    val zqland = Place.Id("zq_land")
    val scope =
      Place.Scope(
        Map(zqland -> Place.Scope.Reach(place = zqland, label = Place.Label("Zqland"), within = Vector(zqland)))
      )
    val asked = Event.Query.Filter(
      places = Vector(Event.Query.Filter.Places("zq_land, Zqcove, nowhere")),
      namedPlaces = Map(Place.Name.Value("Zqcove") -> Vector(Place.Id("zq_cove")))
    )
    val places = EventSources.scopeOf(asked, scope, Search.Linked.Anything).places
    assertEquals(
      places.get(Filter.PlaceWord("zq_land")),
      Some(Search.Reach.Within(Place.Label("Zqland"), Vector(zqland)))
    )
    assertEquals(places.get(Filter.PlaceWord("Zqcove")), Some(Search.Reach.Named(Vector(Place.Id("zq_cove")))))
    assertEquals(places.get(Filter.PlaceWord("nowhere")), None)
