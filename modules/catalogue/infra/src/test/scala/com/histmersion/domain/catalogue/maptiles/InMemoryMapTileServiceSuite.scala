package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.events.{EventService, GeometryCodec}
import domain.catalogue.places.{CatalogueState, PlaceService}
import domain.catalogue.places.stored.SiteTypeDecoder
import util.identity.Ids

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final class InMemoryMapTileServiceSuite extends MapTileServiceContract:
  protected def withFixture[A](use: MapTileServiceContract.Fixture => A): A =
    val state = AtomicReference(CatalogueState.empty)
    val settings = MapTileServiceContract.settings
    val clock = Clock.fixed(Instant.parse("2026-12-12T00:00:00Z"), ZoneOffset.UTC)
    val events = EventService.InMemory(
      state,
      GeometryCodec(),
      EventService.Proximity(
        EventService.Tolerance.Km(150.0),
        EventService.Tolerance.Years(100L),
        EventService.Limit(100),
        EventService.Tolerance.Km(300.0),
        EventService.Tolerance.Years(100L)
      ),
      clock,
      Ids(clock, Random(11))
    )
    use(
      MapTileServiceContract.Fixture(
        MapTileService.InMemory(
          state,
          MvtWriter(),
          MapTileServiceContract.live(settings),
          events,
          GeometryCodec(),
          SiteTypeDecoder()
        ),
        PlaceService.InMemory(state),
        events,
        settings
      )
    )
