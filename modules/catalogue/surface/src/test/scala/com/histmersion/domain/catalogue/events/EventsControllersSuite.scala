package com.histmersion
package domain.catalogue.events

import api.catalogue.events.{Event as WireEvent, EventsOperations}
import domain.catalogue.places.{CatalogueState, PlaceScopeService}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class EventsControllersSuite extends FunSuite:
  private def event(id: Event.Id): Event = Event(
    id = id,
    label = Event.Label("catalogue event"),
    kind = Event.Kind("eruption"),
    timeSpan = Event.TimeSpan(),
    historicity = Event.Historicity.Attested,
    placeId = None,
    parentId = None,
    description = None,
    citekey = None,
    scale = Event.Scale.Local,
    scaleStated = Event.ScaleStated.Inferred,
    tier = Event.Tier.Catalogue,
    precision = Event.Precision.Undated,
    central = None,
    plusMinus = None,
    datingMethod = None,
    names = Vector.empty,
    catalogue = None,
    wikidata = None,
    geometry = None,
    creator = None,
    createdAt = None
  )

  test("leads preserve the requested page size and offset"):
    val records = Vector(event(Event.Id("a")), event(Event.Id("b")), event(Event.Id("c")))
    val state = AtomicReference(CatalogueState(events = records.map(record => record.id -> record).toMap))
    val geometry = new Event.Geometry.Codec:
      def parse(document: Event.Geometry) = fail("the paging fixture has no geometry")
      def outline(document: Event.Geometry, tolerance: EventService.GeoTolerance) =
        fail("the paging fixture has no geometry")
    val controllers = EventsControllers(
      events = EventService.InMemory(
        state,
        geometry = geometry,
        proximity = EventService.Proximity(
          linksKm = EventService.Tolerance.Km(150.0),
          linksYears = EventService.Tolerance.Years(100L),
          findingsLimit = EventService.Limit(12),
          leadsKm = EventService.Tolerance.Km(300.0),
          leadsYears = EventService.Tolerance.Years(100L)
        )
      ),
      placeScope = PlaceScopeService.InMemory(state),
      limits = EventsControllers.Limits(
        pageSize = EventsControllers.Limits.PageSize(50),
        correctionsPageSize = EventsControllers.Limits.PageSize(50),
        maxPage = EventsControllers.Limits.MaxPage(500),
        fullSetMax = EventsControllers.Limits.FullSetMax(500),
        mapLimit = EventsControllers.Limits.MapLimit(50),
        outlineTolerance = EventsControllers.Limits.OutlineTolerance(0.01),
        leadsKm = EventsControllers.Limits.LeadsKm(300.0),
        leadsYears = EventsControllers.Limits.LeadsYears(100L)
      )
    )
    val input: EventsOperations.ListInput = (
      None,
      Vector.empty,
      Vector.empty,
      None,
      None,
      Some(EventsOperations.Limit(1)),
      Some(EventsOperations.Offset(1)),
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None
    )
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    assertEquals(controllers.leads(input).map(_.leads.map(_.eventId)), Right(Vector(WireEvent.Id("b"))))
