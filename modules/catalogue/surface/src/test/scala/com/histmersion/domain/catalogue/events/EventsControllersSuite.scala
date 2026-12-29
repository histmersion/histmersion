package com.histmersion
package domain.catalogue.events

import api.catalogue.events.{Event as WireEvent, EventsOperations}
import api.kernel.time.Year as WireYear
import domain.catalogue.places.{CatalogueState, Place, PlaceScopeService}
import domain.kernel.contribution.PluginContribution
import domain.kernel.creator.Creator
import domain.kernel.entity.Id as EntityId
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import util.database.SharedState
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class EventsControllersSuite extends FunSuite:
  private given Creator = Creator.Unattributed(Creator.Surface.Rest)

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

  private val pointCodec: Event.Geometry.Codec = new Event.Geometry.Codec:
    def parse(document: Event.Geometry) =
      Right(Event.Geometry.Shape(kind = Event.Geometry.Shape.Kind.Point, points = Vector.empty))
    def outline(document: Event.Geometry, tolerance: EventService.GeoTolerance) =
      fail("the controller fixture has no outlines")
    def point(at: Place.Point) =
      Event.Geometry.lifted(s"point ${Place.Lat.rawOf(at.lat)} ${Place.Lon.rawOf(at.lon)}")

  private def controllers(
      state: SharedState[CatalogueState],
      citing: Event.ArticleRef.Citing = Event.ArticleRef.Citing.none
  ): EventsControllers =
    EventsControllers(
      events = EventService.InMemory(
        state,
        geometry = pointCodec,
        proximity = EventService.Proximity(
          linksKm = EventService.Tolerance.Km(150.0),
          linksYears = EventService.Tolerance.Years(100L),
          findingsLimit = EventService.Limit(12),
          leadsKm = EventService.Tolerance.Km(300.0),
          leadsYears = EventService.Tolerance.Years(100L)
        ),
        clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC),
        ids = Ids(Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC), Random(23))
      ),
      placeScope = PlaceScopeService.InMemory(state),
      limits = EventsControllers.Limits(
        pageSize = EventsControllers.Limits.PageSize(50),
        correctionsPageSize = EventsControllers.Limits.PageSize(50),
        maxPage = EventsControllers.Limits.MaxPage(500),
        fullSetMax = EventsControllers.Limits.FullSetMax(500),
        citingArticles = EventsControllers.Limits.CitingArticles(1),
        mapLimit = EventsControllers.Limits.MapLimit(50),
        outlineTolerance = EventsControllers.Limits.OutlineTolerance(0.01),
        leadsKm = EventsControllers.Limits.LeadsKm(300.0),
        leadsYears = EventsControllers.Limits.LeadsYears(100L),
        nearby = Event.Lead.Nearby.Settings(
          km = EventService.Tolerance.Km(300.0),
          largeVei = Event.CatalogueRef.Vei(5),
          largeMagnitude = Event.CatalogueRef.Magnitude(7.0),
          limit = EventService.Limit(15)
        )
      ),
      geometry = pointCodec,
      standing = CatalogueStanding(
        PluginContribution.Directory.of(installed = Map.empty, known = Map.empty),
        JobService.InMemory(
          SharedState(Map.empty[EntityId[Job], Job]),
          Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC),
          Ids(Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC), Random(31))
        ),
        CatalogueStanding.Registered.none
      ),
      citing = citing
    )

  private def patch: WireEvent.Patch = WireEvent.Patch(
    label = None,
    kind = None,
    timeSpan = None,
    historicity = None,
    geometry = None,
    lat = None,
    lon = None,
    placeId = None,
    parentId = None,
    description = None,
    citekey = None,
    scale = None,
    wikidata = None,
    datings = None,
    edges = None,
    participants = None
  )

  private def stated(scale: Event.Scale): Event = event(Event.Id("a"))
    .modify(_.scale)
    .setTo(scale)
    .modify(_.scaleStated)
    .setTo(Event.ScaleStated.Stated)
    .modify(_.wikidata)
    .setTo(Some(Event.Wikidata("Q1")))

  test("list passes the asked window, kind and paging to the service"):
    val dated = Vector(
      event(Event.Id("a"))
        .modify(_.timeSpan)
        .setTo(Event.TimeSpan(notBefore = Some(Year(-1300L)), notAfter = Some(Year(-1290L)))),
      event(Event.Id("b"))
        .modify(_.timeSpan)
        .setTo(Event.TimeSpan(notBefore = Some(Year(-1000L)), notAfter = Some(Year(-990L))))
        .modify(_.kind)
        .setTo(Event.Kind("battle"))
    )
    val state = SharedState(CatalogueState(events = dated.map(record => record.id -> record).toMap))
    def input(
        from: Option[WireYear] = None,
        to: Option[WireYear] = None,
        kind: Option[EventsOperations.Kind] = None,
        limit: Option[EventsOperations.Limit] = None,
        offset: Option[EventsOperations.Offset] = None
    ): EventsOperations.ListInput =
      (
        None,
        Vector.empty,
        Vector.empty,
        from,
        to,
        limit,
        offset,
        None,
        None,
        kind,
        None,
        None,
        None,
        None,
        None,
        EventsOperations.SourceFacets.none
      )
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    def listed(asked: EventsOperations.ListInput) = controllers(state).list(asked).map(_.events.map(_.id))
    assertEquals(
      listed(input(from = Some(WireYear(-1400L)), to = Some(WireYear(-1200L)))),
      Right(Vector(WireEvent.Id("a")))
    )
    assertEquals(listed(input(to = Some(WireYear(-1350L)))), Right(Vector.empty))
    assertEquals(listed(input(from = Some(WireYear(-1100L)))), Right(Vector(WireEvent.Id("b"))))
    assertEquals(listed(input(kind = Some(EventsOperations.Kind("battle")))), Right(Vector(WireEvent.Id("b"))))
    assertEquals(
      listed(input(limit = Some(EventsOperations.Limit(1)))),
      Right(Vector(WireEvent.Id("a")))
    )
    assertEquals(
      listed(input(limit = Some(EventsOperations.Limit(1)), offset = Some(EventsOperations.Offset(1)))),
      Right(Vector(WireEvent.Id("b")))
    )

  test("an event answers with the articles citing its sources, as the research port gives them"):
    val state = SharedState(CatalogueState(events = Map(Event.Id("a") -> event(Event.Id("a")))))
    val citing: Event.ArticleRef.Citing = _ =>
      Right(
        Vector(
          Event.ArticleRef(
            slug = Event.ArticleRef.Slug("sea-peoples"),
            title = Event.ArticleRef.Title("The Sea Peoples"),
            citekey = Event.Citekey("zq1990_raids")
          ),
          Event.ArticleRef(
            slug = Event.ArticleRef.Slug("walls"),
            title = Event.ArticleRef.Title("The walls, past the setting's cap"),
            citekey = Event.Citekey("zq1990_raids")
          )
        )
      )
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    assertEquals(
      controllers(state, citing).show(WireEvent.Id("a")).map(_.articles),
      Right(
        Vector(
          WireEvent.Article(
            slug = WireEvent.ArticleSlug("sea-peoples"),
            title = WireEvent.ArticleTitle("The Sea Peoples"),
            citekey = WireEvent.Citekey("zq1990_raids")
          )
        )
      )
    )
    val refused: Event.ArticleRef.Citing = _ => Left(NonEmptyVector.one(Event.Problem.Missing(Event.Id("a"))))
    assert(controllers(state, refused).show(WireEvent.Id("a")).isLeft)

  test("every source facet of an event list reaches the filter the events' sources are chosen by"):
    val facets = EventsOperations.SourceFacets(
      author = Vector(EventsOperations.SourceFacets.Author("Renfrew")),
      topic = Vector(EventsOperations.SourceFacets.Topic("trade, war")),
      status = Vector(EventsOperations.SourceFacets.Status("current")),
      yearFrom = Some(WireYear(1990L)),
      yearTo = Some(WireYear(2000L)),
      minLon = Some(EventsOperations.SourceFacets.Degrees(20.0)),
      minLat = Some(EventsOperations.SourceFacets.Degrees(30.0)),
      maxLon = Some(EventsOperations.SourceFacets.Degrees(30.0)),
      maxLat = Some(EventsOperations.SourceFacets.Degrees(40.0)),
      goal = Some(EventsOperations.SourceFacets.Goal(" bronze-age "))
    )
    def input(asked: EventsOperations.SourceFacets): EventsOperations.ListInput =
      (None, Vector.empty, Vector.empty, None, None, None, None, None, None, None, None, None, None, None, None, asked)
    val filter = controllers(SharedState(CatalogueState())).queryOf(input(facets)).map(_.filter)
    assertEquals(filter.map(_.authors), Right(Vector(Event.Query.Filter.Author("Renfrew"))))
    assertEquals(
      filter.map(_.topics),
      Right(Vector(Event.Query.Filter.Topic("trade"), Event.Query.Filter.Topic("war")))
    )
    assertEquals(filter.map(_.statuses), Right(Vector(Event.Query.Filter.Status("current"))))
    assertEquals(
      filter.map(_.published),
      Right(Event.Query.Filter.Published(from = Some(Year(1990L)), to = Some(Year(2000L))))
    )
    assertEquals(filter.map(_.box), Right(Event.Query.Area.parse(Event.Query.Area.Raw("20,30,30,40"))))
    assertEquals(filter.map(_.goal), Right(Some(Event.Query.Filter.Goal("bronze-age"))))
    val bare = controllers(SharedState(CatalogueState()))
      .queryOf(input(facets.modify(_.minLat).setTo(None)))
      .map(_.filter.box)
    assertEquals(bare, Right(None))

  test("corrections default to the unagreed and narrow to the asked status"):
    def correction(id: Event.Correction.Id, status: Event.Correction.Status): Event.Correction =
      Event.Correction(
        id = id,
        targetKind = Event.Correction.TargetKind("event"),
        targetId = Event.Correction.TargetId("a"),
        value = Event.Correction.Value.Label(Event.Label("ours")),
        upstream = Some(Event.Catalogue("gvp")),
        upstreamValue = Event.Correction.Value.Label(Event.Label("theirs")),
        upstreamNow = None,
        status = status,
        label = None,
        createdAt = Event.Correction.CreatedAt("2026-12-05T10:15:30Z"),
        checkedAt = None
      )
    val state = SharedState(
      CatalogueState(
        events = Map(Event.Id("a") -> event(Event.Id("a"))),
        corrections = Vector(
          correction(Event.Correction.Id(1L), Event.Correction.Status.Active),
          correction(Event.Correction.Id(2L), Event.Correction.Status.Agreed),
          correction(Event.Correction.Id(3L), Event.Correction.Status.Conflict)
        )
      )
    )
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    def statuses(asked: Option[EventsOperations.Status]) =
      controllers(state).corrections(None, asked, None, None).map(_.corrections.map(_.status.shown).sorted)
    assertEquals(statuses(None), Right(Vector("active", "conflict")))
    assertEquals(statuses(Some(EventsOperations.Status("agreed"))), Right(Vector("agreed")))
    assertEquals(statuses(Some(EventsOperations.Status("conflict"))), Right(Vector("conflict")))

  test("leads preserve the requested page size and offset"):
    val records = Vector(event(Event.Id("a")), event(Event.Id("b")), event(Event.Id("c")))
    val state = SharedState(CatalogueState(events = records.map(record => record.id -> record).toMap))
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
      None,
      EventsOperations.SourceFacets.none
    )
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    assertEquals(controllers(state).leads(input).map(_.leads.map(_.eventId)), Right(Vector(WireEvent.Id("b"))))

  test("a patch's point becomes the event's own geometry, auto forgets the stated scale, an empty item clears it"):
    val state = SharedState(CatalogueState(events = Map(Event.Id("a") -> stated(Event.Scale.Regional))))
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val changed = controllers(state)
      .patch(
        (
          WireEvent.Id("a"),
          patch
            .modify(_.lat)
            .setTo(Some(WireEvent.Lat(34.5)))
            .modify(_.lon)
            .setTo(Some(WireEvent.Lon(36.6)))
            .modify(_.scale)
            .setTo(Some(WireEvent.Scale("auto")))
            .modify(_.wikidata)
            .setTo(Some(WireEvent.Wikidata("")))
        )
      )
      .getOrElse(fail("patch"))
    assertEquals(changed.geometry, Some(WireEvent.Geometry("point 34.5 36.6")))
    assertEquals(changed.event.scaleStated, WireEvent.ScaleStated(literal = false))
    assertEquals(changed.wikidata, None)

  test("a patch refuses a half point, a point beside a geometry, a malformed item and an unknown scale"):
    val state = SharedState(CatalogueState(events = Map(Event.Id("a") -> event(Event.Id("a")))))
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val asked = controllers(state)
    def refused(body: WireEvent.Patch) = asked.patch((WireEvent.Id("a"), body)).left.map(_.toVector)
    assertEquals(
      refused(patch.modify(_.lat).setTo(Some(WireEvent.Lat(34.5)))),
      Left(Vector(Event.Problem.PartialPoint))
    )
    assertEquals(
      refused(
        patch
          .modify(_.geometry)
          .setTo(Some(WireEvent.Geometry("""{"type":"Point","coordinates":[1,2]}""")))
          .modify(_.lat)
          .setTo(Some(WireEvent.Lat(1.0)))
          .modify(_.lon)
          .setTo(Some(WireEvent.Lon(2.0)))
      ),
      Left(Vector(Event.Problem.GeometryAndPoint))
    )
    assertEquals(
      refused(patch.modify(_.lat).setTo(Some(WireEvent.Lat(95.0))).modify(_.lon).setTo(Some(WireEvent.Lon(2.0)))),
      Left(Vector(Place.Problem.PointOutOfRange(Place.Lat(95.0), Place.Lon(2.0))))
    )
    assertEquals(
      refused(patch.modify(_.wikidata).setTo(Some(WireEvent.Wikidata("not an item")))),
      Left(Vector(Event.Problem.MalformedWikidata(Event.Malformed("not an item"))))
    )
    assertEquals(
      refused(patch.modify(_.scale).setTo(Some(WireEvent.Scale("huge")))).map(_ => ()).left.map(_.size),
      Left(1)
    )

  test("a correction's values render as JSON text whatever their characters"):
    assertEquals(
      EventsControllers.correctionText(
        Event.Correction.Value.Description(Some(Event.Description("one\ntwo\t\"three\"")))
      ),
      "\"one\\ntwo\\t\\\"three\\\"\""
    )
    assertEquals(EventsControllers.correctionText(Event.Correction.Value.Description(None)), "null")
    assertEquals(
      EventsControllers.correctionText(
        Event.Correction.Value.Geometry(Some(Event.Geometry("""{ "type": "Point", "coordinates": [25.4, 36.4] }""")))
      ),
      """{"type":"Point","coordinates":[25.4,36.4]}"""
    )
    assertEquals(
      EventsControllers.correctionText(
        Event.Correction.Value.TimeSpan(Event.TimeSpan(notBefore = Some(Year(-1650L)), notAfter = Some(Year(-1600L))))
      ),
      """{"notBefore":-1650,"beginBy":null,"endFrom":null,"notAfter":-1600}"""
    )

  test("a conflict reads as master's lint line, scalars unquoted and cut at 60 characters"):
    val conflict = Event.Correction(
      id = Event.Correction.Id(3L),
      targetKind = Event.Correction.TargetKind.Event,
      targetId = Event.Correction.TargetId("gvp_13879"),
      value = Event.Correction.Value.Label(Event.Label("Thera, by a person")),
      upstream = Some(Event.Catalogue("gvp")),
      upstreamValue = Event.Correction.Value.Label(Event.Label("Eruption of Santorini")),
      upstreamNow = Some(Event.Correction.Value.Label(Event.Label.lifted("x" * 70))),
      status = Event.Correction.Status.Conflict,
      label = None,
      createdAt = Event.Correction.CreatedAt("2026-12-12T10:00:00Z"),
      checkedAt = None
    )
    val line = EventsControllers.Conflict.of(conflict)
    assertEquals(line.target, WireEvent.TargetId("gvp_13879"))
    assertEquals(
      line.detail,
      EventsControllers.Conflict.Detail.lifted(
        "label: kept “Thera, by a person” by hand; the catalogue (gvp) said “Eruption of Santorini” and now says “" +
          ("x" * 60) + "”"
      )
    )

  test("the import skips read as master's reasons"):
    assertEquals(
      Vector(
        EventJobs.Skip.OutsideArea,
        EventJobs.Skip.VeiBelowOutside(EventJobs.Vei(4)),
        EventJobs.Skip.MagnitudeBelowRegion(EventJobs.Magnitude(6.5)),
        EventJobs.Skip.NoPosition,
        EventJobs.Skip.After(Year(499L)),
        EventJobs.Skip.OverLimit
      ).map(EventsControllers.skipText),
      Vector(
        "outside --bbox",
        "VEI below 4 outside the region",
        "magnitude below 6.5",
        "no position",
        "after 499",
        "over --limit"
      )
    )

  test("an import of a configured catalogue no plugin serves is Unavailable before any job is created"):
    val state = SharedState(CatalogueState.empty)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val rig = EventsJobRunnerSuite.Rig(state, EventJobs.Catalogues.unregistered, None)
    val asked = WireEvent.ImportRequest(
      provider = WireEvent.Provider("gvp"),
      dryRun = WireEvent.DryRun(literal = false),
      limit = None,
      bbox = None,
      from = Some(WireYear(-2000L)),
      to = None,
      minVei = None,
      minMagnitude = None,
      refresh = WireEvent.Refresh(literal = false)
    )
    assertEquals(
      controllers(state).importJob(asked, rig.writes).left.map(_.toVector),
      Left(Vector(Event.Problem.CatalogueUnavailable(Event.Catalogue("gvp"))))
    )
    assertEquals(
      controllers(state)
        .importJob(asked.modify(_.provider).setTo(WireEvent.Provider("nowhere")), rig.writes)
        .left
        .map(_.toVector.size),
      Left(1)
    )
    assertEquals(rig.created, 0)
    assertEquals(
      controllers(state)
        .importJob(asked.modify(_.bbox).setTo(Some(WireEvent.Bbox("not a box"))), rig.writes)
        .left
        .map(_.toVector),
      Left(Vector(Event.Problem.MalformedArea(Event.Malformed("not a box"))))
    )
