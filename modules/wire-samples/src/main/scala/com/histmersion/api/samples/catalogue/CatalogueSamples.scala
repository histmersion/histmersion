package com.histmersion
package api.samples.catalogue

import api.catalogue.events.Event
import api.catalogue.places.Place
import api.kernel.time.Year
import api.samples.WireSample

object CatalogueSamples:
  def eventsGeo: Event.Geo.List =
    Event.Geo.List(
      events = Vector.empty,
      unplaced = Event.Geo.List.Unplaced(0),
      imprecise = Event.Geo.List.Imprecise(0)
    )

  def eventSummary: Event.Summary =
    Event.Summary(
      id = Event.Id("vesuvius-79"),
      label = Event.Label("The eruption of Vesuvius"),
      kind = Event.Kind("eruption"),
      timeSpan =
        Event.TimeSpan(notBefore = Some(Year(79L)), beginBy = None, endFrom = None, notAfter = Some(Year(79L))),
      historicity = Event.Historicity("historical"),
      placeId = None,
      parentId = None,
      description = Some(Event.Description("Pompeii and Herculaneum are buried.")),
      citekey = None,
      scale = Event.Scale("local"),
      scaleStated = Event.ScaleStated(literal = true),
      tier = Event.Tier("attested"),
      precision = Event.Precision("exact"),
      central = None,
      plusMinus = None,
      datingMethod = None
    )

  def eventsPage: Event.Page =
    Event.Page(
      total = Event.Page.Total(1),
      events = Vector(eventSummary),
      offset = Event.Page.Offset(0),
      next = None
    )

  def event: Event.Entry =
    Event.Entry(
      event = eventSummary,
      geometry = None,
      parent = None,
      children = Vector.empty,
      datings = Vector.empty,
      edges = Vector.empty,
      participants = Vector.empty,
      wikidata = None,
      media = Vector.empty,
      tier = Event.Tier("attested"),
      names = Vector.empty,
      catalogue = Vector.empty,
      sources = Vector.empty,
      findings = Vector.empty,
      articles = Vector.empty,
      candidates = Vector.empty,
      leads = Vector.empty,
      corrections = Vector.empty,
      creator = None,
      createdAt = None
    )

  def placeHit: Place.Hit =
    Place.Hit(
      id = Place.Id("pleiades:589796"),
      label = Place.Label("Knossos"),
      kind = Place.Kind("settlement"),
      periodStart = Some(Year(-900L)),
      periodEnd = Some(Year(400L)),
      source = None,
      names = Place.Names("Knossos"),
      matchedName = None,
      findings = Place.Findings(3),
      contested = Place.Contested(literal = false),
      dating = Place.Dating.Stated,
      importSource = None
    )

  def exported: Vector[WireSample] = Vector(
    WireSample.of(WireSample.File("catalogue/events-geo"), eventsGeo),
    WireSample.of(WireSample.File("catalogue/event"), event),
    WireSample.of(WireSample.File("catalogue/events-page"), eventsPage),
    WireSample.of(WireSample.File("catalogue/place-hit"), placeHit)
  )
