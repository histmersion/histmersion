package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import domain.kernel.time.Year

import munit.FunSuite

final class EventMergeSuite extends FunSuite:
  private val gvp = Event.Catalogue("gvp")
  private val noaa = Event.Catalogue("noaa")
  private val wikidata = Event.Catalogue("wikidata")

  private val eruption = Event.Kind("eruption")
  private val santorini = Some(Place.Point(Place.Lat(36.4), Place.Lon(25.4)))

  private val tolerance = EventMerge.Tolerance(
    km = EventService.Tolerance.Km.lifted(50.0),
    years = EventService.Tolerance.Years.lifted(25L)
  )

  private def between(first: Year, last: Year): Event.TimeSpan =
    Event.TimeSpan(notBefore = Some(first), notAfter = Some(last))

  private def record(
      provider: Event.Catalogue,
      id: Event.CatalogueRecord.ProviderId,
      span: Event.TimeSpan,
      kind: Event.Kind = eruption,
      at: Option[Place.Point] = santorini,
      item: Option[Event.Wikidata] = None,
      group: Option[Event.CatalogueRecord.Group] = None
  ): Event.CatalogueRecord =
    Event.CatalogueRecord(
      provider = provider,
      providerId = id,
      url = None,
      label = Event.Label.lifted(Event.CatalogueRecord.ProviderId.rawOf(id)),
      kind = kind,
      timeSpan = span,
      central = None,
      plusMinus = None,
      datingMethod = None,
      lat = at.map(_.lat),
      lon = at.map(_.lon),
      vei = None,
      magnitude = None,
      deaths = None,
      historicity = Event.Historicity("attested"),
      description = None,
      names = Vector.empty,
      wikidata = item,
      group = group,
      raw = None
    )

  private def storedOf(record: Event.CatalogueRecord, id: Event.Id): EventMerge.Stored =
    EventMerge.Stored(
      id = id,
      kind = record.kind,
      timeSpan = record.timeSpan,
      point = record.point,
      wikidata = record.wikidata,
      keys = Set(record.key)
    )

  private def placements(
      records: Vector[Event.CatalogueRecord],
      stored: Vector[EventMerge.Stored]
  ): Vector[EventMerge.Placement] =
    EventMerge.place(records = records, stored = stored, tolerance = tolerance).map(_._2)

  private def kindTimePlace(record: Event.CatalogueRecord, id: Event.Id): EventMerge.Placement =
    EventMerge.Placement.Existing(id, EventMerge.Rationale.SameKindTimePlace(EventTaxonomy.canonical(record.kind), id))

  private def fresh(record: Event.CatalogueRecord): EventMerge.Placement =
    EventMerge.Placement.New(record.eventId, EventMerge.Rationale.Fresh)

  private val minoanSpan = between(first = Year(-1624L), last = Year(-1596L))
  private val minoanGvp = record(provider = gvp, id = Event.CatalogueRecord.ProviderId("13879"), span = minoanSpan)
  private val thera = Event.Id("thera")

  test("a record already stored lands on its event, whatever else matches"):
    val other = record(
      provider = noaa,
      id = Event.CatalogueRecord.ProviderId("1"),
      span = between(first = Year(-1610L), last = Year(-1600L))
    )
    val stored = Vector(storedOf(other, Event.Id("other")), storedOf(minoanGvp, Event.Id("kept")))
    assertEquals(
      placements(Vector(minoanGvp), stored),
      Vector(EventMerge.Placement.Existing(Event.Id("kept"), EventMerge.Rationale.Recorded(minoanGvp.key)))
    )

  test("a stored event with the record's Wikidata item is matched next"):
    val item = Event.Wikidata("Q1053990")
    val minoan = record(
      provider = wikidata,
      id = Event.CatalogueRecord.ProviderId("Q1053990"),
      span = between(first = Year(-1620L), last = Year(-1600L)),
      item = Some(item)
    )
    val stored = Vector(
      storedOf(
        record(provider = gvp, id = Event.CatalogueRecord.ProviderId("13879"), span = minoanSpan, item = Some(item)),
        thera
      )
    )
    assertEquals(
      placements(Vector(minoan), stored),
      Vector(EventMerge.Placement.Existing(thera, EventMerge.Rationale.SameWikidata(item)))
    )

  test("another catalogue's stored event of the same kind, time and place is matched; the same catalogue's is not"):
    val near = between(first = Year(-1615L), last = Year(-1605L))
    val noaaOne = record(provider = noaa, id = Event.CatalogueRecord.ProviderId("77"), span = near)
    val stored = Vector(storedOf(minoanGvp, thera))
    assertEquals(placements(Vector(noaaOne), stored), Vector(kindTimePlace(noaaOne, thera)))
    val gvpOther = record(provider = gvp, id = Event.CatalogueRecord.ProviderId("13880"), span = near)
    assertEquals(placements(Vector(gvpOther), stored), Vector(fresh(gvpOther)))

  test("too far in time or space, or of another kind, stays apart"):
    val stored = Vector(storedOf(minoanGvp, thera))
    val near = between(first = Year(-1615L), last = Year(-1605L))
    val late = record(
      provider = noaa,
      id = Event.CatalogueRecord.ProviderId("1"),
      span = between(first = Year(-1500L), last = Year(-1490L))
    )
    val far = record(
      provider = noaa,
      id = Event.CatalogueRecord.ProviderId("2"),
      span = near,
      at = Some(Place.Point(Place.Lat(38.0), Place.Lon(15.0)))
    )
    val quake =
      record(provider = noaa, id = Event.CatalogueRecord.ProviderId("3"), span = near, kind = Event.Kind("earthquake"))
    assertEquals(placements(Vector(late, far, quake), stored), Vector(late, far, quake).map(fresh))

  test("records of one run merge across catalogues; one catalogue's eruptions of a volcano stay apart"):
    val volcano = Some(Event.CatalogueRecord.Group("volcano:212040"))
    val first =
      record(provider = gvp, id = Event.CatalogueRecord.ProviderId("13879"), span = minoanSpan, group = volcano)
    val second = record(
      provider = gvp,
      id = Event.CatalogueRecord.ProviderId("13880"),
      span = between(first = Year(-1615L), last = Year(-1600L)),
      group = volcano
    )
    val other = record(
      provider = noaa,
      id = Event.CatalogueRecord.ProviderId("9"),
      span = between(first = Year(-1618L), last = Year(-1602L)),
      at = None,
      group = volcano
    )
    assertEquals(
      placements(Vector(first, second, other), Vector.empty),
      Vector(
        fresh(first),
        fresh(second),
        EventMerge.Placement.New(second.eventId, EventMerge.Rationale.MergedAcrossCatalogues)
      )
    )

  test("a run record joins the stored event an earlier record of the run was placed on"):
    val stored = Vector(storedOf(minoanGvp, thera))
    val item = Event.Wikidata("Q1")
    val undated = record(
      provider = noaa,
      id = Event.CatalogueRecord.ProviderId("1"),
      span = between(first = Year(-1615L), last = Year(-1605L)),
      at = None
    )
    val named = record(
      provider = wikidata,
      id = Event.CatalogueRecord.ProviderId("Q1"),
      span = between(first = Year(-1617L), last = Year(-1603L)),
      at = Some(Place.Point(Place.Lat(36.41), Place.Lon(25.39))),
      item = Some(item)
    )
    val sameItem = record(
      provider = wikidata,
      id = Event.CatalogueRecord.ProviderId("Q2"),
      span = between(first = Year(-1000L), last = Year(-900L)),
      at = None,
      item = Some(item)
    )
    assertEquals(
      placements(Vector(minoanGvp, undated, named, sameItem), stored),
      Vector(
        EventMerge.Placement.Existing(thera, EventMerge.Rationale.Recorded(minoanGvp.key)),
        fresh(undated),
        kindTimePlace(named, thera),
        EventMerge.Placement.Existing(thera, EventMerge.Rationale.MergedInRun)
      )
    )

  test("the best fit wins among several candidates: the larger overlap first"):
    val minoan = record(
      provider = noaa,
      id = Event.CatalogueRecord.ProviderId("1"),
      span = between(first = Year(-1620L), last = Year(-1600L))
    )
    val close = storedOf(
      record(
        provider = gvp,
        id = Event.CatalogueRecord.ProviderId("a"),
        span = between(first = Year(-1621L), last = Year(-1599L))
      ),
      Event.Id("z_close")
    )
    val loose = storedOf(
      record(
        provider = gvp,
        id = Event.CatalogueRecord.ProviderId("b"),
        span = between(first = Year(-1700L), last = Year(-1590L))
      ),
      Event.Id("a_loose")
    )
    assertEquals(placements(Vector(minoan), Vector(loose, close)), Vector(kindTimePlace(minoan, Event.Id("z_close"))))

  test("placements come back in the records' order"):
    val later = record(
      provider = noaa,
      id = Event.CatalogueRecord.ProviderId("b"),
      span = between(first = Year(-100L), last = Year(-90L)),
      at = None
    )
    val earlier = record(
      provider = gvp,
      id = Event.CatalogueRecord.ProviderId("a"),
      span = between(first = Year(-500L), last = Year(-490L)),
      at = None
    )
    assertEquals(
      EventMerge.place(records = Vector(later, earlier), stored = Vector.empty, tolerance = tolerance).map(_._1),
      Vector(later, earlier)
    )

  test("overlap honours the year tolerance and near needs both points"):
    val one = between(first = Year(-100L), last = Year(-90L))
    val other = between(first = Year(-60L), last = Year(-50L))
    assert(EventMerge.overlaps(one = one, other = other, years = EventService.Tolerance.Years.lifted(15L)))
    assert(!EventMerge.overlaps(one = one, other = other, years = EventService.Tolerance.Years.lifted(10L)))
    assert(
      !EventMerge.overlaps(one = one, other = Event.TimeSpan(), years = EventService.Tolerance.Years.lifted(1000L))
    )
    assert(EventMerge.near(one = santorini, other = santorini, km = EventService.Tolerance.Km.lifted(0.0)))
    assert(!EventMerge.near(one = santorini, other = None, km = EventService.Tolerance.Km.lifted(1000.0)))
