package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.Attestation
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.data.diagnostics.Figure
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Locale

abstract class EventServiceContract extends FunSuite:
  protected def clock: Clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC)

  protected def withService[A](use: EventService => A): A
  protected def withSeeded[A](use: EventService => A): A
  protected def withUndated[A](use: EventService => A): A
  protected def withFindings[A](use: EventService => A): A
  protected def withOutlines[A](use: EventService => A): A
  protected def withRelations[A](use: EventService => A): A
  protected def withLiteral[A](use: EventService => A): A

  protected def literal: Event = zzWar
    .modify(_.label)
    .setTo(Event.Label("100% complete_phase"))
    .modify(_.central)
    .setTo(Some(Event.Central(0L)))
    .modify(_.plusMinus)
    .setTo(Some(Event.PlusMinus(150L)))
    .modify(_.precision)
    .setTo(Event.Precision.Approximate)

  protected def passage: Event.Candidate.Passage = Event.Candidate.Passage(
    name = Event.Candidate.Passage.Name("Eruption"),
    quote = Event.Candidate.Passage.Quote("eruption"),
    start = Event.Candidate.Passage.Start(7L),
    end = Event.Candidate.Passage.End(15L),
    context = Event.Candidate.Passage.Context("Sample eruption nearby.")
  )

  protected def outlinePlace: Place = Place(
    id = Place.Id("zz_area"),
    label = Place.Label("Outline region"),
    geometry = Some(Place.Geometry("""{"type":"Polygon","coordinates":[[[10,10],[20,10],[20,20],[10,20],[10,10]]]}"""))
  )

  protected def clippedOutline: Place.Geometry =
    Place.Geometry("""{"type":"Polygon","coordinates":[[[10,10],[11,10.001],[12,10],[12,12],[10,12],[10,10]]]}""")

  protected def outlineEvent: Event = zzWar
    .modify(_.id)
    .setTo(Event.Id("zz_region"))
    .modify(_.label)
    .setTo(Event.Label("Clipped region"))
    .modify(_.geometry)
    .setTo(None)
    .modify(_.placeId)
    .setTo(Some(outlinePlace.id))

  protected def proximity: EventService.Proximity = EventService.Proximity(
    linksKm = EventService.Tolerance.Km(150.0),
    linksYears = EventService.Tolerance.Years(100L),
    findingsLimit = EventService.Limit(3),
    leadsKm = EventService.Tolerance.Km(300.0),
    leadsYears = EventService.Tolerance.Years(100L)
  )

  protected def locatedFindings: Vector[Event.FindingRef.Located] = Vector(
    located("near_a", Some(25.4), first = -1610L, last = -1600L),
    located("near_b", Some(25.4), first = -1610L, last = -1600L),
    located("near_c", Some(25.5), first = -1610L, last = -1600L),
    located("late", Some(25.4), first = -1496L, last = -1490L),
    located("too_late", Some(25.4), first = -1495L, last = -1490L),
    located("wide", Some(27.5), first = -1610L, last = -1600L),
    located("far", Some(30.0), first = -1610L, last = -1600L),
    located("unplaced", None, first = -1610L, last = -1600L),
    located("unbounded", Some(25.4), first = -1610L, last = -1600L).modify(_.period.end).setTo(None),
    located("inherited", Some(34.5), first = -1310L, last = -1300L)
      .modify(_.point)
      .setTo(Some(Place.Point(lat = Place.Lat(40.1), lon = Place.Lon(34.5))))
  )

  private def located(id: String, lon: Option[Double], first: Long, last: Long): Event.FindingRef.Located =
    Event.FindingRef.Located(
      id = Event.FindingRef.Id.lifted(id),
      citekey = Event.Citekey("zzvolc2004_ash"),
      claim = Event.FindingRef.Claim.lifted(id),
      point = lon.map(value => Place.Point(lat = Place.Lat(36.4), lon = Place.Lon.lifted(value))),
      period = Place.Period(
        start = Year.lift.parsed(Event.RawYear.lifted(first)).toOption,
        end = Year.lift.parsed(Event.RawYear.lifted(last)).toOption
      )
    )

  protected def undated: Event = zzWar
    .modify(_.id)
    .setTo(Event.Id("zz_undated"))
    .modify(_.label)
    .setTo(Event.Label("Undated event"))
    .modify(_.timeSpan)
    .setTo(Event.TimeSpan())
    .modify(_.precision)
    .setTo(Event.Precision.Undated)
    .modify(_.description)
    .setTo(None)
    .modify(_.geometry)
    .setTo(None)

  protected val catalogues: Vector[Event.CatalogueInfo] = Vector(
    Event.CatalogueInfo(
      id = Event.CatalogueInfo.Id("gvp"),
      title = Event.CatalogueInfo.Title("Smithsonian Global Volcanism Program"),
      licence = Event.CatalogueInfo.Licence("terms of use"),
      citation = Event.CatalogueInfo.Citation("GVP citation"),
      home = Event.CatalogueInfo.Home("gvp-home")
    )
  )

  protected val zzHill: Place =
    Place(
      id = Place.Id("zz_hill"),
      label = Place.Label("Zzhill"),
      kind = Place.Kind("site"),
      geometry = Some(Place.Geometry("""{"type":"Point","coordinates":[34.5,40.1]}"""))
    )

  protected val zzBattle: Event = Event(
    id = Event.Id("zz_battle"),
    label = Event.Label("Battle of Zzhill"),
    kind = Event.Kind("battle"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1310L)), notAfter = Some(Year(-1290L))),
    historicity = Event.Historicity("attested"),
    placeId = Some(Place.Id("zz_hill")),
    parentId = None,
    description = Some(Event.Description("fought below the walls")),
    citekey = Some(Event.Citekey("zzhill1990_battle")),
    scale = Event.Scale.Local,
    scaleStated = Event.ScaleStated.Inferred,
    tier = Event.Tier.Attested,
    precision = Event.Precision.Precise,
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

  protected val zzFire: Event = Event(
    id = Event.Id("zz_fire"),
    label = Event.Label("Zzhill burns"),
    kind = Event.Kind("destruction"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1290L)), notAfter = Some(Year(-1270L))),
    historicity = Event.Historicity("attested"),
    placeId = Some(Place.Id("zz_hill")),
    parentId = Some(Event.Id("zz_battle")),
    description = None,
    citekey = None,
    scale = Event.Scale.Local,
    scaleStated = Event.ScaleStated.Inferred,
    tier = Event.Tier.Attested,
    precision = Event.Precision.Precise,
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

  protected val zzWar: Event = Event(
    id = Event.Id("zz_war"),
    label = Event.Label("The Zzmarch war"),
    kind = Event.Kind("war"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1320L)), notAfter = Some(Year(-1280L))),
    historicity = Event.Historicity("attested"),
    placeId = None,
    parentId = None,
    description = Some(Event.Description("a war of the march lords")),
    citekey = None,
    scale = Event.Scale.Regional,
    scaleStated = Event.ScaleStated.Stated,
    tier = Event.Tier.Catalogue,
    precision = Event.Precision.Precise,
    central = None,
    plusMinus = None,
    datingMethod = None,
    names = Vector.empty,
    catalogue = None,
    wikidata = None,
    geometry = Some(Event.Geometry("""{"type":"Polygon","coordinates":[[[30,36],[40,36],[40,42],[30,42],[30,36]]]}""")),
    creator = None,
    createdAt = None
  )

  protected val gvp: Event = Event(
    id = Event.Id("gvp_13879"),
    label = Event.Label("An eruption, named by a person"),
    kind = Event.Kind("eruption"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L))),
    historicity = Event.Historicity("attested"),
    placeId = None,
    parentId = None,
    description = Some(Event.Description("edited")),
    citekey = None,
    scale = Event.Scale.Local,
    scaleStated = Event.ScaleStated.Inferred,
    tier = Event.Tier.Catalogue,
    precision = Event.Precision.Precise,
    central = Some(Event.Central(-1610L)),
    plusMinus = Some(Event.PlusMinus(14L)),
    datingMethod = Some(Event.DatingMethod("Isotopic: 14C (calibrated)")),
    names = Vector(Event.Names("Eruption of Santorini")),
    catalogue = Some(Event.Catalogue("gvp")),
    wikidata = None,
    geometry = Some(Event.Geometry("""{"type":"Point","coordinates":[25.4,36.4]}""")),
    creator = None,
    createdAt = None
  )

  protected val gvpRecord: Event.CatalogueRecord = Event.CatalogueRecord(
    provider = Event.Catalogue("gvp"),
    providerId = Event.CatalogueRecord.ProviderId.lifted("13879"),
    url = Some(Event.CatalogueRecord.Url.lifted("gvp-url")),
    label = Event.Label("Eruption of Santorini"),
    kind = Event.Kind("eruption"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L))),
    central = Some(Event.Central(-1610L)),
    plusMinus = Some(Event.PlusMinus(14L)),
    datingMethod = Some(Event.DatingMethod("Isotopic: 14C (calibrated)")),
    lat = Some(Place.Lat(36.4)),
    lon = Some(Place.Lon(25.4)),
    vei = Some(Event.CatalogueRecord.Vei.lifted(7)),
    magnitude = None,
    deaths = None,
    historicity = Event.Historicity("attested"),
    description = Some(Event.Description("Confirmed Eruption at Santorini; VEI 7")),
    names = Vector(Event.Names("Santorini eruption")),
    wikidata = None,
    group = Some(Event.CatalogueRecord.Group.lifted("volcano:212040")),
    raw = None
  )

  protected def seededState: CatalogueState =
    CatalogueState.empty
      .modify(_.places)
      .using(_ + (zzHill.id -> zzHill))
      .modify(_.events)
      .using(_ ++ Map(zzBattle.id -> zzBattle, zzFire.id -> zzFire, zzWar.id -> zzWar, gvp.id -> gvp))
      .modify(_.eventAliases)
      .using(_ + ("zz_ash" -> gvp.id))
      .modify(_.attestations)
      .using(
        _ :+ Attestation(
          id = Attestation.Id.lifted(1L),
          citekey = Event.Citekey.lifted("zzvolc2004_ash"),
          targetType = Attestation.TargetType.Event,
          targetId = Attestation.TargetId.lifted("zz_fire"),
          quote = None
        )
      )
      .modify(_.eventDatings)
      .using(
        _ :+ Event.Dating(
          eventId = gvp.id,
          citekey = Event.Citekey("zzvolc2004_ash"),
          timeSpan = Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L))),
          method = Some(Event.Dating.Method("14C")),
          note = Some(Event.Dating.Note("calibrated"))
        )
      )
      .modify(_.eventEdges)
      .using(
        _ :+ Event.Edge(
          srcId = zzBattle.id,
          dstId = zzFire.id,
          kind = Event.Edge.Kind("caused"),
          citekey = Event.Citekey("zzhill1990_battle"),
          note = None
        )
      )
      .modify(_.eventParticipants)
      .using(
        _ :+ Event.Participant(
          eventId = zzBattle.id,
          actor = Event.Participant.Actor("Zzhill defenders"),
          role = Event.Participant.Role("defender"),
          citekey = Some(Event.Citekey("zzhill1990_battle"))
        )
      )
      .modify(_.corrections)
      .using(
        _ ++ Vector(
          correction(
            1L,
            Event.Correction.Status.Active,
            Event.Correction.Value.Historicity(Event.Historicity("legendary")),
            Event.Correction.Value.Historicity(Event.Historicity("attested"))
          ),
          correction(
            2L,
            Event.Correction.Status.Agreed,
            Event.Correction.Value.Label(Event.Label("agreed label")),
            Event.Correction.Value.Label(Event.Label("original"))
          ),
          correction(
            3L,
            Event.Correction.Status.Conflict,
            Event.Correction.Value.Description(Some(Event.Description("conflicting"))),
            Event.Correction.Value.Description(Some(Event.Description("original")))
          )
        )
      )
      .modify(_.catalogueRecords)
      .using(_ + (gvp.id -> Vector(gvpRecord)))
      .modify(_.candidates)
      .using(
        _ ++ Map(
          gvp.id -> Vector(
            Event.Candidate(
              eventId = gvp.id,
              citekey = Event.Citekey("zzvolc2004_ash"),
              score = Event.Candidate.Score(0.4),
              status = Event.Candidate.Status.Proposed,
              findings = Vector(Event.Candidate.Finding("zzvolc2004_ash#0")),
              passages = Vector(passage),
              reasons = Vector(Event.Candidate.Reason("near")),
              title = Some(Event.Candidate.Title("Ash over Zzport"))
            )
          ),
          zzBattle.id -> Vector(
            Event.Candidate(
              eventId = zzBattle.id,
              citekey = Event.Citekey("zzhill1990_battle"),
              score = Event.Candidate.Score(0.9),
              status = Event.Candidate.Status.Confirmed,
              findings = Vector.empty,
              passages = Vector.empty,
              reasons = Vector.empty,
              title = Some(Event.Candidate.Title("Battle of Zzhill"))
            )
          )
        )
      )
      .modify(_.catalogueRefs)
      .using(
        _ + (gvp.id -> Vector(
          Event.CatalogueRef(
            provider = Event.Catalogue("gvp"),
            providerId = Event.CatalogueRef.ProviderId("13879"),
            url = Some(Event.CatalogueRef.Url("gvp-url")),
            title = Event.CatalogueRef.Title("Smithsonian Global Volcanism Program"),
            licence = Event.CatalogueRef.Licence("terms of use"),
            citation = Event.CatalogueRef.Citation("GVP citation"),
            vei = Some(Event.CatalogueRef.Vei.lifted(7)),
            magnitude = None,
            deaths = None,
            retrievedAt = None
          )
        ))
      )

  protected def correction(
      id: Long,
      status: Event.Correction.Status,
      value: Event.Correction.Value,
      upstreamValue: Event.Correction.Value
  ): Event.Correction =
    Event.Correction(
      id = Event.Correction.Id.lifted(id),
      targetKind = Event.Correction.TargetKind("event"),
      targetId = Event.Correction.TargetId("gvp_13879"),
      value = value,
      upstream = Some(Event.Catalogue("gvp")),
      upstreamValue = upstreamValue,
      upstreamNow = None,
      status = status,
      label = Some(Event.Correction.Label("An eruption, named by a person")),
      createdAt = Event.Correction.CreatedAt("2026-12-05T10:15:30Z"),
      checkedAt = None
    )

  protected def relationState: CatalogueState = seededState
    .modify(_.events)
    .using(_.updatedWith(gvp.id)(_.map(_.modify(_.tier).setTo(Event.Tier.Attested))))
    .modify(_.attestations)
    .using(
      _ ++ Vector(
        Attestation(
          id = Attestation.Id.lifted(30L),
          citekey = Event.Citekey.lifted("zzvolc2004_ash"),
          targetType = Attestation.TargetType.Event,
          targetId = Attestation.TargetId.lifted(Event.Id.rawOf(gvp.id)),
          quote = Some(Attestation.Quote.lifted("Later quote"))
        ),
        Attestation(
          id = Attestation.Id.lifted(20L),
          citekey = Event.Citekey.lifted("zzvolc2004_ash"),
          targetType = Attestation.TargetType.Event,
          targetId = Attestation.TargetId.lifted(Event.Id.rawOf(gvp.id)),
          quote = Some(Attestation.Quote.lifted("First quote"))
        ),
        Attestation(
          id = Attestation.Id.lifted(40L),
          citekey = Event.Citekey.lifted("zzhill1990_battle"),
          targetType = Attestation.TargetType.Event,
          targetId = Attestation.TargetId.lifted(Event.Id.rawOf(gvp.id)),
          quote = Some(Attestation.Quote.lifted("Other source"))
        ),
        Attestation(
          id = Attestation.Id.lifted(50L),
          citekey = Event.Citekey.lifted("zzhill1990_battle"),
          targetType = Attestation.TargetType.Event,
          targetId = Attestation.TargetId.lifted(Event.Id.rawOf(zzBattle.id)),
          quote = Some(Attestation.Quote.lifted("Primary quote"))
        )
      )
    )
    .modify(_.eventDatings)
    .using(_ :+ Event.Dating(gvp.id, Event.Citekey("zzhill1990_battle"), Event.TimeSpan(), None, None))
    .modify(_.eventEdges)
    .using(
      _ ++ Vector(
        Event.Edge(
          srcId = zzWar.id,
          dstId = zzBattle.id,
          Event.Edge.Kind("related"),
          Event.Citekey("zzvolc2004_ash"),
          None
        ),
        Event.Edge(
          srcId = zzBattle.id,
          dstId = zzWar.id,
          Event.Edge.Kind("caused"),
          Event.Citekey("zzvolc2004_ash"),
          None
        ),
        Event.Edge(
          srcId = zzFire.id,
          dstId = zzBattle.id,
          Event.Edge.Kind("caused"),
          Event.Citekey("zzvolc2004_ash"),
          None
        ),
        Event.Edge(
          srcId = zzBattle.id,
          dstId = zzWar.id,
          Event.Edge.Kind("associated"),
          Event.Citekey("zzvolc2004_ash"),
          None
        )
      )
    )
    .modify(_.eventParticipants)
    .using(
      _ ++ Vector(
        Event
          .Participant(zzBattle.id, Event.Participant.Actor("A defenders"), Event.Participant.Role("defender"), None),
        Event.Participant(zzBattle.id, Event.Participant.Actor("Z attackers"), Event.Participant.Role("attacker"), None)
      )
    )
    .modify(_.corrections)
    .using(
      _ ++ Vector(
        correction(
          5L,
          Event.Correction.Status.Conflict,
          Event.Correction.Value.Kind(Event.Kind("eruption")),
          Event.Correction.Value.Kind(Event.Kind("original"))
        ),
        correction(
          4L,
          Event.Correction.Status.Active,
          Event.Correction.Value.Geometry(Some(Event.Geometry("""{"type":"Point","coordinates":[25.4,36.4]}"""))),
          Event.Correction.Value.Geometry(None)
        )
      )
    )
    .modify(_.candidates)
    .using(
      _.updated(
        gvp.id,
        Vector(
          Event.Candidate(
            gvp.id,
            Event.Citekey("zzvolc2004_ash"),
            Event.Candidate.Score(0.4),
            Event.Candidate.Status.Proposed,
            Vector.empty,
            Vector.empty,
            Vector.empty,
            None
          ),
          Event.Candidate(
            gvp.id,
            Event.Citekey("zzhill1990_battle"),
            Event.Candidate.Score(0.4),
            Event.Candidate.Status.Proposed,
            Vector.empty,
            Vector.empty,
            Vector.empty,
            None
          ),
          Event.Candidate(
            gvp.id,
            Event.Citekey("zzorder2026"),
            Event.Candidate.Score(0.9),
            Event.Candidate.Status.Proposed,
            Vector.empty,
            Vector.empty,
            Vector.empty,
            None
          )
        )
      )
    )
    .modify(_.catalogueRefs)
    .using(_.updatedWith(gvp.id)(_.map { rows =>
      val first = rows.headOption.getOrElse(fail("catalogue reference"))
      rows ++ Vector(
        first
          .modify(_.provider)
          .setTo(Event.Catalogue("aaa"))
          .modify(_.providerId)
          .setTo(Event.CatalogueRef.ProviderId("2")),
        first
          .modify(_.provider)
          .setTo(Event.Catalogue("aaa"))
          .modify(_.providerId)
          .setTo(Event.CatalogueRef.ProviderId("1"))
      )
    }))

  test("entry relations use the database ordering regardless of insertion order"):
    withRelations { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      def entry(id: Event.Id): Event.Entry =
        events.get(id).fold(problems => fail(problems.toString), identity).getOrElse(fail("entry"))
      val eruption = entry(gvp.id)
      assertEquals(eruption.event.tier, Event.Tier.Attested)
      assertEquals(
        eruption.sources.map(s => (s.citekey, s.quote)),
        Vector(
          (Event.Citekey("zzhill1990_battle"), Some(Event.SourceRef.Quote("Other source"))),
          (Event.Citekey("zzvolc2004_ash"), Some(Event.SourceRef.Quote("First quote")))
        )
      )
      assertEquals(
        eruption.datings.map(_.citekey),
        Vector(Event.Citekey("zzhill1990_battle"), Event.Citekey("zzvolc2004_ash"))
      )
      assertEquals(
        eruption.corrections.map(_.id),
        Vector(
          Event.Correction.Id(3L),
          Event.Correction.Id(4L),
          Event.Correction.Id(1L),
          Event.Correction.Id(5L),
          Event.Correction.Id(2L)
        )
      )
      assertEquals(
        eruption.candidates.map(_.citekey),
        Vector(Event.Citekey("zzorder2026"), Event.Citekey("zzhill1990_battle"), Event.Citekey("zzvolc2004_ash"))
      )
      assertEquals(
        eruption.catalogueRefs.map(row => (row.provider, row.providerId)),
        Vector(
          (Event.Catalogue("aaa"), Event.CatalogueRef.ProviderId("1")),
          (Event.Catalogue("aaa"), Event.CatalogueRef.ProviderId("2")),
          (Event.Catalogue("gvp"), Event.CatalogueRef.ProviderId("13879"))
        )
      )
      val battle = entry(zzBattle.id)
      assertEquals(
        battle.sources.map(s => (s.citekey, s.via, s.quote)),
        Vector(
          (Event.Citekey("zzhill1990_battle"), Event.SourceRef.Via("citekey"), None)
        )
      )
      assertEquals(
        battle.edges.map(row => (row.kind, row.srcId, row.dstId)),
        Vector(
          (Event.Edge.Kind("associated"), zzBattle.id, zzWar.id),
          (Event.Edge.Kind("caused"), zzBattle.id, zzFire.id),
          (Event.Edge.Kind("caused"), zzBattle.id, zzWar.id),
          (Event.Edge.Kind("caused"), zzFire.id, zzBattle.id),
          (Event.Edge.Kind("related"), zzWar.id, zzBattle.id)
        )
      )
      assertEquals(
        battle.participants.map(_.actor),
        Vector(
          Event.Participant.Actor("Z attackers"),
          Event.Participant.Actor("A defenders"),
          Event.Participant.Actor("Zzhill defenders")
        )
      )
      val page = events
        .corrections(None, Some(gvp.id), EventService.Limit(Int.MaxValue), EventService.Offset(1))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        page.corrections.map(_.id),
        Vector(Event.Correction.Id(5L), Event.Correction.Id(4L), Event.Correction.Id(1L))
      )
    }

  private def ids(page: Event.Page): Vector[String] = page.events.map(e => Event.Id.rawOf(e.id))

  test("the events figure counts every stored event, as the unfiltered list's total does"):
    withSeeded { events =>
      assertEquals(events.counted, Right(Figure.Count(4L)))
    }

  test("list orders by span, label, id and pages with next"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val all = events.list(Event.Query()).toOption.get
      assertEquals(ids(all), Vector("gvp_13879", "zz_war", "zz_battle", "zz_fire"))
      assertEquals(Event.Page.Total.rawOf(all.total), 4)
      val paged = events
        .list(
          Event.Query(filter =
            Event.Query.Filter(
              limit = Some(Event.Query.Filter.Limit(2)),
              offset = Some(Event.Query.Filter.Offset(1))
            )
          )
        )
        .toOption
        .get
      assertEquals(ids(paged), Vector("zz_war", "zz_battle"))
      assertEquals(paged.next.map(Event.Page.Offset.rawOf(_)), Some(3))
    }

  test("an offset beyond the final page never wraps into a negative next page"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val page = events
        .list(
          Event.Query(filter = Event.Query.Filter(offset = Some(Event.Query.Filter.Offset(Int.MaxValue))))
        )
        .getOrElse(fail("list"))
      assertEquals(page.events, Vector.empty)
      assertEquals(page.next, None)
      assertEquals(Event.Page.Total.rawOf(page.total), 4)
    }

  test("a maximum page size after a nonzero offset keeps the remaining list and leads"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val page = events
        .list(
          Event.Query(filter =
            Event.Query.Filter(
              limit = Some(Event.Query.Filter.Limit(Int.MaxValue)),
              offset = Some(Event.Query.Filter.Offset(1))
            )
          )
        )
        .getOrElse(fail("large page"))
      assertEquals(ids(page), Vector("zz_war", "zz_battle", "zz_fire"))
      assertEquals(page.next, None)
      val leads = events
        .leads(
          Event.Query(),
          EventService.Tolerance.Km(300.0),
          EventService.Tolerance.Years(100L),
          EventService.Limit(Int.MaxValue),
          EventService.Offset(1)
        )
        .getOrElse(fail("large leads"))
      assertEquals(leads.leads.map(_.eventId), Vector(zzWar.id))
      assertEquals(Event.Lead.Page.Total.rawOf(leads.total), 2)
    }

  test("title restricts event labels independently of source filters"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      def listed(title: String, tags: Vector[Event.Query.Filter.Tags]): Vector[String] =
        ids(
          events
            .list(
              Event
                .Query(filter = Event.Query.Filter(title = Some(Event.Query.Filter.Title.lifted(title)), tags = tags))
            )
            .getOrElse(fail("title"))
        )
      assertEquals(listed("Zzmarch", Vector.empty), Vector("zz_war"))
      assertEquals(listed("burns", Vector(Event.Query.Filter.Tags("oracle"))), Vector("zz_fire"))
      assertEquals(listed("Zzmarch", Vector(Event.Query.Filter.Tags("oracle"))), Vector.empty)
    }

  test("bounds, blanks, whitespace and comma lists normalize before filtering"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val reversed = Event.Query(filter = Event.Query.Filter(from = Some(Year(-1200L)), to = Some(Year(-1400L))))
      assertEquals(events.list(reversed).map(ids), Right(Vector("zz_war", "zz_battle", "zz_fire")))
      val normalized = Event.Query(
        filter = Event.Query.Filter(
          q = Some(Event.Query.Filter.Q(" ")),
          tags = Vector(Event.Query.Filter.Tags(" oracle, , ORACLE ")),
          places = Vector(Event.Query.Filter.Places(" missing, Zzhill, ")),
          title = Some(Event.Query.Filter.Title(" "))
        ),
        text = Some(Event.Query.Text(" ")),
        kind = Some(Event.Query.Kind(" ")),
        historicity = Some(Event.Query.Historicity(" ")),
        placeId = Some(Place.Id(" ")),
        tier = Some(Event.Query.Tier(" "))
      )
      assertEquals(events.list(normalized).map(ids), Right(Vector("zz_battle")))
      assertEquals(
        events.list(normalized.modify(_.filter.tags).setTo(Vector(Event.Query.Filter.Tags("missing")))).map(ids),
        Right(Vector.empty)
      )
      assertEquals(
        events.list(Event.Query(filter = Event.Query.Filter(q = Some(Event.Query.Filter.Q(" Ash "))))).map(ids),
        Right(Vector("zz_fire"))
      )
    }

  test("undated events sort last in both list and lead pages"):
    withUndated { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val last = events
        .list(
          Event.Query(filter =
            Event.Query.Filter(limit = Some(Event.Query.Filter.Limit(1)), offset = Some(Event.Query.Filter.Offset(4)))
          )
        )
        .getOrElse(fail("last page"))
      assertEquals(ids(last), Vector("zz_undated"))
      assertEquals(last.next, None)
      val lead = events
        .leads(
          Event.Query(),
          EventService.Tolerance.Km(300.0),
          EventService.Tolerance.Years(100L),
          EventService.Limit(1),
          EventService.Offset(2)
        )
        .getOrElse(fail("last lead"))
      assertEquals(lead.leads.map(_.eventId), Vector(Event.Id("zz_undated")))
      assertEquals(Event.Lead.Page.Total.rawOf(lead.total), 3)
      val filtered = Event.Query(filter = Event.Query.Filter(from = Some(Year(-1700L)), to = Some(Year(-1200L))))
      assertEquals(
        events.list(filtered).map(ids),
        Right(Vector("gvp_13879", "zz_war", "zz_battle", "zz_fire", "zz_undated"))
      )
      val filteredLeads = events
        .leads(
          filtered,
          EventService.Tolerance.Km(300.0),
          EventService.Tolerance.Years(100L),
          EventService.Limit(10),
          EventService.Offset(0)
        )
        .getOrElse(fail("filtered leads"))
      assertEquals(filteredLeads.leads.map(_.eventId), Vector(gvp.id, zzWar.id, undated.id))
      assertEquals(Event.Lead.Page.Total.rawOf(filteredLeads.total), 3)
    }

  test("list filters by text, kind, period, place, tier and historicity"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val text = events.list(Event.Query(text = Some(Event.Query.Text("zzhill")))).toOption.get
      assertEquals(ids(text), Vector("zz_battle", "zz_fire"))
      val kind = events.list(Event.Query(kind = Some(Event.Query.Kind("battle")))).toOption.get
      assertEquals(ids(kind), Vector("zz_battle"))
      val natural = events.list(Event.Query(kind = Some(Event.Query.Kind("natural")))).toOption.get
      assertEquals(ids(natural), Vector("gvp_13879"))
      val period = events
        .list(
          Event.Query(filter =
            Event.Query.Filter(
              from = Some(Year(-1305L)),
              to = Some(Year(-1295L))
            )
          )
        )
        .toOption
        .get
      assertEquals(ids(period), Vector("zz_war", "zz_battle"))
      val place = events.list(Event.Query(placeId = Some(Place.Id("zz_hill")))).toOption.get
      assertEquals(ids(place), Vector("zz_battle", "zz_fire"))
      val tier = events.list(Event.Query(tier = Some(Event.Query.Tier("catalogue")))).toOption.get
      assertEquals(ids(tier), Vector("gvp_13879", "zz_war"))
      val attested = events.list(Event.Query(historicity = Some(Event.Query.Historicity("attested")))).toOption.get
      assertEquals(attested.events.size, 4)
    }

  test("text and title treat SQL wildcard characters literally on lists and maps"):
    withLiteral { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      Vector("%", "_").foreach { value =>
        val text = Event.Query(text = Some(Event.Query.Text.lifted(value)))
        val title = Event.Query(filter = Event.Query.Filter(title = Some(Event.Query.Filter.Title.lifted(value))))
        Vector(text, title).foreach { query =>
          assertEquals(events.list(query).map(page => page.events.map(_.id)), Right(Vector(literal.id)))
          assertEquals(
            events.geo(query, Event.Geo.Limit(10), EventService.GeoTolerance(0.01)).map(_.events.map(_.event.id)),
            Right(Vector(literal.id))
          )
          assertEquals(
            events
              .geo(query, Event.Geo.Limit(10), EventService.GeoTolerance(0.01))
              .map(_.events.flatMap(_.dating).map(Event.Geo.Dating.rawOf)),
            Right(Vector("1 BCE ± 150"))
          )
        }
      }
    }

  test("candidate passages retain their structured fields"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(events.get(gvp.id).map(_.toVector.flatMap(_.candidates.flatMap(_.passages))), Right(Vector(passage)))
    }

  test("list narrows by the source set's citekeys"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val byTag = events
        .list(
          Event.Query(filter =
            Event.Query.Filter(
              tags = Vector(Event.Query.Filter.Tags("oracle"))
            )
          )
        )
        .toOption
        .get
      assertEquals(ids(byTag), Vector("zz_battle", "zz_fire"))
    }

  test("area filters compare both event and inherited-place geometry envelopes"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val inside = Event.Query.Area(
        minLon = Place.Lon(31.0),
        minLat = Place.Lat(37.0),
        maxLon = Place.Lon(32.0),
        maxLat = Place.Lat(38.0)
      )
      val outside = Event.Query.Area(
        minLon = Place.Lon(0.0),
        minLat = Place.Lat(0.0),
        maxLon = Place.Lon(1.0),
        maxLat = Place.Lat(1.0)
      )
      val touching = Event.Query.Area(
        minLon = Place.Lon(40.0),
        minLat = Place.Lat(42.0),
        maxLon = Place.Lon(41.0),
        maxLat = Place.Lat(43.0)
      )
      assertEquals(events.list(Event.Query(area = Some(inside))).map(ids), Right(Vector("zz_war")))
      assertEquals(events.list(Event.Query(area = Some(outside))).map(ids), Right(Vector.empty))
      assertEquals(events.list(Event.Query(area = Some(touching))).map(ids), Right(Vector("zz_war")))
      val local = Event.Query.Area(
        minLon = Place.Lon(34.4),
        minLat = Place.Lat(40.0),
        maxLon = Place.Lon(34.6),
        maxLat = Place.Lat(40.2)
      )
      assertEquals(
        events.list(Event.Query(area = Some(local))).map(ids),
        Right(Vector("zz_war", "zz_battle", "zz_fire"))
      )
    }

  test("regional outlines use clipped place geometry and simplify at the requested tolerance"):
    withOutlines { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      def mapped(tolerance: Double): Event.Geo.List = events
        .geo(Event.Query(), Event.Geo.Limit(20), EventService.GeoTolerance.lifted(tolerance))
        .toOption
        .get
      val original = mapped(0.0).events.find(_.event.id == outlineEvent.id).getOrElse(fail("regional event"))
      assertEquals(Place.Lat.rawOf(original.lat), 15.0)
      assertEquals(Place.Lon.rawOf(original.lon), 15.0)
      assertEquals(original.outline.map(Event.Geo.Outline.rawOf), Some(Place.Geometry.rawOf(clippedOutline)))
      val simplified = mapped(0.01).events.find(_.event.id == outlineEvent.id).getOrElse(fail("simplified region"))
      assertEquals(
        simplified.outline.map(Event.Geo.Outline.rawOf),
        Some("""{"type":"Polygon","coordinates":[[[10,10],[12,10],[12,12],[10,12],[10,10]]]}""")
      )
      val own = mapped(0.01).events.find(_.event.id == zzWar.id).getOrElse(fail("own geometry"))
      assertEquals(own.outline.map(Event.Geo.Outline.rawOf), zzWar.geometry.map(Event.Geometry.rawOf))
    }

  test("get assembles the entry and resolves an alias"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val entry = events.get(Event.Id("zz_ash")).toOption.get.getOrElse(fail("entry"))
      assertEquals(Event.Id.rawOf(entry.event.id), "gvp_13879")
      assertEquals(entry.datings.size, 1)
      assertEquals(
        entry.corrections.map(_.id),
        Vector(Event.Correction.Id(3L), Event.Correction.Id(1L), Event.Correction.Id(2L))
      )
      assertEquals(entry.candidates.size, 1)
      assertEquals(entry.catalogueRefs.size, 1)
      assert(entry.sources.isEmpty)
      val fire = events.get(Event.Id("zz_fire")).toOption.get.getOrElse(fail("fire"))
      assertEquals(fire.sources.map(s => Event.Citekey.rawOf(s.citekey)), Vector("zzvolc2004_ash"))
      val battle = events.get(Event.Id("zz_battle")).toOption.get.getOrElse(fail("battle"))
      assertEquals(battle.children.map(e => Event.Id.rawOf(e.id)), Vector("zz_fire"))
      assertEquals(battle.edges.size, 1)
      assertEquals(battle.participants.size, 1)
      assertEquals(battle.sources.map(s => Event.Citekey.rawOf(s.citekey)), Vector("zzhill1990_battle"))
      assert(events.get(Event.Id("zz_gone")).toOption.get.isEmpty)
    }

  test("nearby findings use bounded periods, distance, stable ordering and configured limits"):
    withFindings { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val entry = events.get(gvp.id).toOption.get.getOrElse(fail("entry"))
      assertEquals(
        entry.findings.map(value => Event.FindingRef.Id.rawOf(value.id)),
        Vector("near_a", "near_b", "near_c")
      )
      assertEquals(entry.findings.take(2).map(value => Event.FindingRef.Km.rawOf(value.km)), Vector(0.0, 0.0))
      val farther = entry.findings.lastOption.getOrElse(fail("farther finding"))
      assert(Event.FindingRef.Km.rawOf(farther.km) > 8.0 && Event.FindingRef.Km.rawOf(farther.km) < 10.0)
      assertEquals(farther.periodStart, Some(Year(-1610L)))
      assertEquals(farther.periodEnd, Some(Year(-1600L)))
      assertEquals(entry.lead.map(value => Event.Lead.FindingsNear.rawOf(value.findingsNear)), Some(5))
      def lead(km: Double, years: Long): Event.Lead = events
        .leads(
          Event.Query(),
          EventService.Tolerance.Km.lifted(km),
          EventService.Tolerance.Years.lifted(years),
          EventService.Limit(10),
          EventService.Offset(0)
        )
        .toOption
        .get
        .leads
        .find(_.eventId == gvp.id)
        .getOrElse(fail("lead"))
      assertEquals(Event.Lead.FindingsNear.rawOf(lead(150.0, 100L).findingsNear), 4)
      assertEquals(Event.Lead.FindingsNear.rawOf(lead(300.0, 0L).findingsNear), 4)
      assertEquals(Event.Lead.FindingsNear.rawOf(lead(150.0, 99L).findingsNear), 3)
      assertEquals(Event.Lead.FindingsNear.rawOf(lead(0.0, 100L).findingsNear), 3)
      val inherited = events.get(zzBattle.id).toOption.get.getOrElse(fail("inherited entry"))
      assertEquals(inherited.findings.map(value => Event.FindingRef.Id.rawOf(value.id)), Vector("inherited"))
    }

  private def nearbySettings(km: Double, vei: Int): Event.Lead.Nearby.Settings = Event.Lead.Nearby.Settings(
    km = EventService.Tolerance.Km.lifted(km),
    largeVei = Event.CatalogueRef.Vei.lifted(vei),
    largeMagnitude = Event.CatalogueRef.Magnitude(7.0),
    limit = EventService.Limit(15)
  )

  private def nearbyAsked(
      period: Option[Event.Lead.Nearby.Period],
      text: Event.Lead.Nearby.Text
  ): Event.Lead.Nearby.Asked =
    Event.Lead.Nearby.Asked(citekeys = Vector(Event.Citekey("zzvolc2004_ash")), period = period, text = text)

  private def counted(found: Either[Problems, Vector[Event.Lead.Nearby]]): Either[Problems, Vector[(String, Int)]] =
    found.map(_.map(lead => (Event.Id.rawOf(lead.eventId), Event.Lead.FindingsNear.rawOf(lead.findingsNear))))

  test("an article's leads are large catalogue events near its sources' bounded findings, counted within the radius"):
    withFindings { events =>
      val unnamed = Event.Lead.Nearby.Text("A body about something else entirely.")
      val leads = events.nearby(nearbyAsked(None, unnamed), nearbySettings(km = 300.0, vei = 5))
      assertEquals(counted(leads), Right(Vector("gvp_13879" -> 6)))
      val lead = leads.toOption.flatMap(_.headOption).getOrElse(fail("no lead"))
      assertEquals(lead.size.map(Event.Geo.Size.rawOf), Some("VEI 7"))
      assertEquals(Event.CatalogueInfo.Title.rawOf(lead.provider), "Smithsonian Global Volcanism Program")
      assertEquals(Event.Lead.Years.rawOf(lead.years), "1624 BCE–1596 BCE")
      assertEquals(
        counted(events.nearby(nearbyAsked(None, unnamed), nearbySettings(km = 150.0, vei = 5))),
        Right(Vector("gvp_13879" -> 5))
      )
      val window = Event.Lead.Nearby.Period(start = Year(-1650L), end = Year(-1590L))
      assertEquals(
        counted(events.nearby(nearbyAsked(Some(window), unnamed), nearbySettings(km = 300.0, vei = 5))),
        Right(Vector("gvp_13879" -> 4))
      )
    }

  test("an article's leads leave out small events, other periods, other sources and the events its text names"):
    withFindings { events =>
      val unnamed = Event.Lead.Nearby.Text("A body about something else entirely.")
      assertEquals(
        counted(events.nearby(nearbyAsked(None, unnamed), nearbySettings(km = 300.0, vei = 8))),
        Right(Vector.empty)
      )
      val later = Event.Lead.Nearby.Period(start = Year(-1000L), end = Year(-900L))
      assertEquals(
        counted(events.nearby(nearbyAsked(Some(later), unnamed), nearbySettings(km = 300.0, vei = 5))),
        Right(Vector.empty)
      )
      val elsewhere = nearbyAsked(None, unnamed).modify(_.citekeys).setTo(Vector(Event.Citekey("zznone1900_x")))
      assertEquals(counted(events.nearby(elsewhere, nearbySettings(km = 300.0, vei = 5))), Right(Vector.empty))
      assertEquals(
        counted(events.nearby(elsewhere.modify(_.citekeys).setTo(Vector.empty), nearbySettings(km = 300.0, vei = 5))),
        Right(Vector.empty)
      )
      val named = Event.Lead.Nearby.Text("The ERUPTION OF SANTORINI buried the town.")
      assertEquals(
        counted(events.nearby(nearbyAsked(None, named), nearbySettings(km = 300.0, vei = 5))),
        Right(Vector.empty)
      )
    }

  test("corrections default to the unagreed and can be picked by status"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val all = events
        .corrections(
          status = None,
          event = None,
          limit = EventService.Limit(10),
          offset = EventService.Offset(0)
        )
        .toOption
        .get
      assertEquals(all.corrections.map(c => Event.Correction.Id.rawOf(c.id)), Vector(3L, 1L))
      val active = events
        .corrections(
          status = Some(Event.Correction.Status.Active),
          event = None,
          limit = EventService.Limit(10),
          offset = EventService.Offset(0)
        )
        .toOption
        .get
      assertEquals(active.corrections.map(c => Event.Correction.Id.rawOf(c.id)), Vector(1L))
      val one = events
        .corrections(
          status = None,
          event = Some(Event.Id("gvp_13879")),
          limit = EventService.Limit(1),
          offset = EventService.Offset(0)
        )
        .toOption
        .get
      assertEquals(one.corrections.size, 1)
      assertEquals(Event.Correction.Page.Total.rawOf(one.total), 2)
    }

  test("leads cover the catalogue tier without confirmed sources"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val page = events
        .leads(
          query = Event.Query(tier = Some(Event.Query.Tier("catalogue"))),
          km = EventService.Tolerance.Km(300.0),
          years = EventService.Tolerance.Years(100L),
          limit = EventService.Limit(10),
          offset = EventService.Offset(0)
        )
        .toOption
        .get
      assertEquals(page.leads.map(l => Event.Id.rawOf(l.eventId)), Vector("gvp_13879", "zz_war"))
      val gvpLead = page.leads.find(l => Event.Id.rawOf(l.eventId) == "gvp_13879").get
      assertEquals(Event.Lead.Years.rawOf(gvpLead.years), "1624 BCE–1596 BCE")
      assert(Event.Lead.Text.rawOf(gvpLead.text).contains("VEI 7"))
      assert(gvpLead.actions.size == 4)
    }

  test("leads count eligible events before paging and exclude the attested tier"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val first = events
        .leads(
          Event.Query(),
          EventService.Tolerance.Km(300.0),
          EventService.Tolerance.Years(100L),
          EventService.Limit(1),
          EventService.Offset(0)
        )
        .getOrElse(fail("leads"))
      assertEquals(Event.Lead.Page.Total.rawOf(first.total), 2)
      assertEquals(first.leads.map(_.eventId), Vector(Event.Id("gvp_13879")))
      val attested = events
        .leads(
          Event.Query(tier = Some(Event.Query.Tier("attested"))),
          EventService.Tolerance.Km(300.0),
          EventService.Tolerance.Years(100L),
          EventService.Limit(10),
          EventService.Offset(0)
        )
        .getOrElse(fail("attested leads"))
      assertEquals(Event.Lead.Page.Total.rawOf(attested.total), 0)
      assertEquals(attested.leads, Vector.empty)
    }

  test("catalogues returns the configured ones"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val found = events.catalogues(Vector.empty).toOption.get
      assertEquals(found.map(c => Event.CatalogueInfo.Id.rawOf(c.id)), Vector("gvp"))
      assertEquals(found.map(_.configuration), Vector(Event.CatalogueListing.Configuration.Configured))
    }

  test("catalogues lists an installed catalogue the settings do not name first, as unconfigured"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val noaa = Event.CatalogueInfo(
        id = Event.CatalogueInfo.Id("noaa"),
        title = Event.CatalogueInfo.Title("NOAA"),
        licence = Event.CatalogueInfo.Licence("public-domain"),
        citation = Event.CatalogueInfo.Citation("NOAA NCEI"),
        home = Event.CatalogueInfo.Home("https://www.ngdc.noaa.gov")
      )
      val found = events.catalogues(Vector(noaa)).toOption.get
      assertEquals(
        found.map(c => (Event.CatalogueInfo.Id.rawOf(c.id), c.configuration)),
        Vector(
          "noaa" -> Event.CatalogueListing.Configuration.Unconfigured,
          "gvp" -> Event.CatalogueListing.Configuration.Configured
        )
      )
    }

  test("geo lists the placed events"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val geo = events
        .geo(
          query = Event.Query(),
          limit = Event.Geo.Limit(10),
          tolerance = EventService.GeoTolerance(0.01)
        )
        .toOption
        .get
      assertEquals(
        geo.events.map(g => Event.Id.rawOf(g.event.id)),
        Vector("gvp_13879", "zz_war", "zz_battle", "zz_fire")
      )
      val gvpGeo = geo.events.find(g => Event.Id.rawOf(g.event.id) == "zz_war").get
      assertEquals(Event.Geo.Anchor.rawOf(gvpGeo.anchor), "event")
      assert(gvpGeo.outline.isDefined)
      assertEquals((gvpGeo.lat, gvpGeo.lon), (Place.Lat(39.0), Place.Lon(35.0)))
      val battle = geo.events.find(_.event.id == Event.Id("zz_battle")).getOrElse(fail("battle anchor"))
      assertEquals((battle.lat, battle.lon), (Place.Lat(40.1), Place.Lon(34.5)))
      assertEquals(Event.Geo.Anchor.rawOf(battle.anchor), "place")
      val eruption = geo.events.find(_.event.id == Event.Id("gvp_13879")).getOrElse(fail("eruption anchor"))
      assertEquals((eruption.lat, eruption.lon), (Place.Lat(36.4), Place.Lon(25.4)))
      assertEquals(eruption.size.map(Event.Geo.Size.rawOf), Some("VEI 7"))
    }

  private def emptyPatch: Event.Patch =
    Event.Patch(
      label = None,
      kind = None,
      timeSpan = None,
      historicity = None,
      geometry = None,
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

  private def newPut(label: String, span: Event.TimeSpan, geometry: Option[Event.Geometry] = None): Event.Put =
    Event.Put(
      label = Event.Label.lifted(label),
      kind = Event.Kind("war"),
      timeSpan = span,
      historicity = Event.Historicity("attested"),
      geometry = geometry,
      placeId = None,
      parentId = None,
      description = Some(Event.Description("a war of the march lords")),
      citekey = None,
      scale = Some(Event.Scale.Local),
      datings = Vector.empty,
      edges = Vector.empty,
      participants = Vector.empty
    )

  test("put creates a new event and get assembles it"):
    withService { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val entry = events
        .put(
          Event.Id("zz_new"),
          newPut("A new event", Event.TimeSpan(notBefore = Some(Year(-1320L)), notAfter = Some(Year(-1280L))))
        )
        .getOrElse(fail("put"))
      assertEquals(entry.event.id, Event.Id("zz_new"))
      assertEquals(entry.event.label, Event.Label("A new event"))
      assertEquals(entry.event.scale, Event.Scale.Local)
      assertEquals(entry.event.scaleStated, Event.ScaleStated.Stated)
      val fetched = events.get(Event.Id("zz_new")).toOption.get.getOrElse(fail("get"))
      assertEquals(fetched.event.label, Event.Label("A new event"))
    }

  test(
    "put over an imported event keeps the dating fields while the span is unchanged and clears them when it changes"
  ):
    withSeeded { events =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val same = events
        .put(
          gvp.id,
          newPut(
            "Renamed eruption",
            Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L)))
          )
        )
        .getOrElse(fail("put same span"))
      assertEquals(same.event.label, Event.Label("Renamed eruption"))
      assertEquals(same.event.central, Some(Event.Central(-1610L)))
      assertEquals(same.event.plusMinus, Some(Event.PlusMinus(14L)))
      assertEquals(same.event.datingMethod, Some(Event.DatingMethod("Isotopic: 14C (calibrated)")))
      val moved = events
        .put(
          gvp.id,
          newPut(
            "Renamed eruption",
            Event.TimeSpan(notBefore = Some(Year(-1700L)), notAfter = Some(Year(-1500L)))
          )
        )
        .getOrElse(fail("put moved span"))
      assertEquals(moved.event.central, None)
      assertEquals(moved.event.plusMinus, None)
      assertEquals(moved.event.datingMethod, None)
    }

  test("put refuses malformed geometry"):
    withService { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val refused = events
        .put(
          Event.Id("zz_bad"),
          newPut(
            "Bad geometry",
            Event.TimeSpan(notBefore = Some(Year(-1320L)), notAfter = Some(Year(-1280L))),
            geometry = Some(Event.Geometry("not geojson"))
          )
        )
        .left
        .getOrElse(fail("put should refuse"))
      assert(refused.exists {
        case Event.Problem.MalformedGeometry => true
        case _                               => false
      })
      assertEquals(events.get(Event.Id("zz_bad")).toOption.get.isEmpty, true)
    }

  test("patch applies fields, refuses a missing event, and clears the dating fields when the span changes"):
    withSeeded { events =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val patched = events
        .patch(
          zzWar.id,
          emptyPatch.modify(_.description).setTo(Some(Event.Patch.Change.Set(Event.Description("a new description"))))
        )
        .getOrElse(fail("patch"))
      assertEquals(patched.event.description, Some(Event.Description("a new description")))
      assertEquals(patched.event.label, zzWar.label)
      val missing = events
        .patch(Event.Id("zz_missing"), emptyPatch.modify(_.label).setTo(Some(Event.Label("nope"))))
        .left
        .getOrElse(fail("patch should refuse"))
      assert(missing.exists {
        case Event.Problem.Missing(_) => true
        case _                        => false
      })
      val spanKept = events
        .patch(gvp.id, emptyPatch.modify(_.label).setTo(Some(Event.Label("A person's name"))))
        .getOrElse(fail("patch label"))
      assertEquals(spanKept.event.central, Some(Event.Central(-1610L)))
      val spanMoved = events
        .patch(
          gvp.id,
          emptyPatch
            .modify(_.timeSpan)
            .setTo(Some(Event.TimeSpan(notBefore = Some(Year(-1700L)), notAfter = Some(Year(-1500L)))))
        )
        .getOrElse(fail("patch span"))
      assertEquals(spanMoved.event.central, None)
      assertEquals(spanMoved.event.plusMinus, None)
      assertEquals(spanMoved.event.datingMethod, None)
    }

  test("rename moves the id, records the alias and refuses a missing source or a taken target"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      assertEquals(
        events.rename(from = zzWar.id, Event.Id("zz_war2")).getOrElse(fail("rename")),
        Event.Renamed(from = zzWar.id, to = Event.Id("zz_war2"))
      )
      val moved = events.get(zzWar.id).toOption.get.getOrElse(fail("alias"))
      assertEquals(moved.event.id, Event.Id("zz_war2"))
      val taken = events
        .rename(Event.Id("zz_war2"), to = gvp.id)
        .left
        .getOrElse(fail("rename should refuse"))
      assert(taken.exists {
        case Event.Problem.AlreadyExists(_) => true
        case _                              => false
      })
      val missing = events
        .rename(Event.Id("zz_missing"), Event.Id("zz_x"))
        .left
        .getOrElse(fail("rename should refuse"))
      assert(missing.exists {
        case Event.Problem.Missing(_) => true
        case _                        => false
      })
    }

  test("delete removes the event and refuses a second delete"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      assertEquals(events.delete(zzFire.id).getOrElse(fail("delete")), zzFire.id)
      assertEquals(events.get(zzFire.id).toOption.get.isEmpty, true)
      val again = events.delete(zzFire.id).left.getOrElse(fail("delete should refuse"))
      assert(again.exists {
        case Event.Problem.Missing(_) => true
        case _                        => false
      })
    }

  private def all(events: EventService, id: Event.Id)(using Granted.CatalogueRead): Vector[Event.Correction] =
    Event.Correction.Status.values.toVector.flatMap(status =>
      events
        .corrections(Some(status), Some(id), EventService.Limit(100), EventService.Offset(0))
        .fold(problems => fail(problems.toString), _.corrections)
    )

  private def byField(corrections: Vector[Event.Correction]): Map[Event.Correction.Field, Event.Correction] =
    corrections.map(c => c.field -> c).toMap

  test("patching an imported event records corrections only for the fields its owner record states"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val point = Event.Geometry("""{"type":"Point","coordinates":[25.5,36.5]}""")
      val span = Event.TimeSpan(notBefore = Some(Year(-1650L)), notAfter = Some(Year(-1600L)))
      val text = Event.Description("line one\nline\ttwo \"quoted\"")
      val _ = events
        .patch(
          gvp.id,
          emptyPatch
            .modify(_.label)
            .setTo(Some(Event.Label("A person's name")))
            .modify(_.timeSpan)
            .setTo(Some(span))
            .modify(_.geometry)
            .setTo(Some(Event.Patch.Change.Set(point)))
            .modify(_.description)
            .setTo(Some(Event.Patch.Change.Set(text)))
            .modify(_.citekey)
            .setTo(Some(Event.Citekey("zzvolc2004_ash")))
        )
        .getOrElse(fail("patch"))
      val found = byField(all(events, gvp.id))
      assertEquals(
        found.keySet,
        Set(
          Event.Correction.Field.Label,
          Event.Correction.Field.TimeSpan,
          Event.Correction.Field.Geometry,
          Event.Correction.Field.Description,
          Event.Correction.Field.Historicity
        )
      )
      val label = found(Event.Correction.Field.Label)
      assertEquals(label.status, Event.Correction.Status.Active)
      assertEquals(label.value, Event.Correction.Value.Label(Event.Label("A person's name")))
      assertEquals(label.upstreamValue, Event.Correction.Value.Label(Event.Label("Eruption of Santorini")))
      assertEquals(label.upstream, Some(Event.Catalogue("gvp")))
      val dated = found(Event.Correction.Field.TimeSpan)
      assertEquals(dated.value, Event.Correction.Value.TimeSpan(span))
      assertEquals(dated.upstreamValue, Event.Correction.Value.TimeSpan(gvpRecord.timeSpan))
      assertEquals(dated.createdAt, Event.Correction.CreatedAt("2026-12-12T10:00:00Z"))
      assertEquals(dated.checkedAt, None)
      assertEquals(dated.upstreamNow, None)
      val placed = found(Event.Correction.Field.Geometry)
      assertEquals(placed.value, Event.Correction.Value.Geometry(Some(point)))
      assertEquals(
        placed.upstreamValue,
        Event.Correction.Value.Geometry(Some(Event.Geometry("""{"type":"Point","coordinates":[25.4,36.4]}""")))
      )
      assertEquals(found(Event.Correction.Field.Description).value, Event.Correction.Value.Description(Some(text)))
      assertEquals(found(Event.Correction.Field.Description).status, Event.Correction.Status.Active)
    }

  test("a patch equal to the catalogue's value drops the correction"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = events
        .patch(gvp.id, emptyPatch.modify(_.historicity).setTo(Some(Event.Historicity("attested"))))
        .getOrElse(fail("patch"))
      assertEquals(byField(all(events, gvp.id)).contains(Event.Correction.Field.Historicity), false)
    }

  test("an event no catalogue created records no corrections"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = events
        .patch(zzWar.id, emptyPatch.modify(_.label).setTo(Some(Event.Label("Another war"))))
        .getOrElse(fail("patch"))
      assertEquals(all(events, zzWar.id), Vector.empty)
    }

  test("put over an imported event records every stated field that differs from its owner record"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = events
        .put(gvp.id, newPut("Renamed eruption", gvpRecord.timeSpan))
        .getOrElse(fail("put"))
      val found = byField(all(events, gvp.id))
      assertEquals(
        found.keySet,
        Set(
          Event.Correction.Field.Label,
          Event.Correction.Field.Kind,
          Event.Correction.Field.Description,
          Event.Correction.Field.Geometry
        )
      )
      assertEquals(found(Event.Correction.Field.Geometry).value, Event.Correction.Value.Geometry(None))
    }

  test("scale auto clears the stated scale and an empty Wikidata item clears it"):
    withSeeded { events =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val cleared = events
        .patch(zzWar.id, emptyPatch.modify(_.scale).setTo(Some(Event.Patch.Change.Clear)))
        .getOrElse(fail("patch scale"))
      assertEquals(cleared.event.scaleStated, Event.ScaleStated.Inferred)
      val named = events
        .patch(zzWar.id, emptyPatch.modify(_.wikidata).setTo(Some(Event.Patch.Change.Set(Event.Wikidata("Q42")))))
        .getOrElse(fail("patch wikidata"))
      assertEquals(named.event.wikidata, Some(Event.Wikidata("Q42")))
      val unnamed = events
        .patch(zzWar.id, emptyPatch.modify(_.wikidata).setTo(Some(Event.Patch.Change.Clear)))
        .getOrElse(fail("clear wikidata"))
      assertEquals(unnamed.event.wikidata, None)
    }

  test("duplicate rows and unknown references are refused before anything is written"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val dating = Event.Dating(
        eventId = zzWar.id,
        citekey = Event.Citekey("zzhill1990_battle"),
        timeSpan = Event.TimeSpan(),
        method = None,
        note = None
      )
      assertEquals(
        events.patch(
          zzWar.id,
          emptyPatch
            .modify(_.label)
            .setTo(Some(Event.Label("never stored")))
            .modify(_.datings)
            .setTo(Some(Vector(dating, dating)))
        ),
        Left(NonEmptyVector.one(Event.Problem.DuplicateDating(Event.Citekey("zzhill1990_battle"))))
      )
      assertEquals(
        events.patch(zzWar.id, emptyPatch.modify(_.parentId).setTo(Some(Event.Id("zz_nowhere")))),
        Left(NonEmptyVector.one(Event.Problem.UnknownEvent(Event.Id("zz_nowhere"))))
      )
      assertEquals(
        events.patch(zzWar.id, emptyPatch.modify(_.placeId).setTo(Some(Place.Id("zz_nowhere")))),
        Left(NonEmptyVector.one(Event.Problem.UnknownPlace(Place.Id("zz_nowhere"))))
      )
      assertEquals(
        events.put(
          Event.Id("zz_orphan"),
          newPut("Orphan", Event.TimeSpan()).modify(_.parentId).setTo(Some(Event.Id("zz_nowhere")))
        ),
        Left(NonEmptyVector.one(Event.Problem.UnknownEvent(Event.Id("zz_nowhere"))))
      )
      val kept = events.get(zzWar.id).fold(problems => fail(problems.toString), identity).getOrElse(fail("war"))
      assertEquals(kept.event.label, zzWar.label)
      assertEquals(kept.event.parentId, None)
      assertEquals(events.get(Event.Id("zz_orphan")).map(_.isDefined), Right(false))
    }

  test("rename carries the corrections, datings and aliases to the new id"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val before = all(events, gvp.id).map(_.id).sorted
      val _ = events.rename(Event.Id("zz_ash"), Event.Id("gvp_moved")).getOrElse(fail("rename by alias"))
      assertEquals(all(events, Event.Id("gvp_moved")).map(_.id).sorted, before)
      val moved = events.get(gvp.id).fold(problems => fail(problems.toString), identity).getOrElse(fail("alias"))
      assertEquals(moved.event.id, Event.Id("gvp_moved"))
      assertEquals(moved.datings.map(_.citekey), Vector(Event.Citekey("zzvolc2004_ash")))
      assertEquals(
        events.aliasMap,
        Right(Map(Event.Id("zz_ash") -> Event.Id("gvp_moved"), gvp.id -> Event.Id("gvp_moved")))
      )
    }

  test("known finds an event by id, by an old id and by its record uid, which a rename keeps and a delete ends"):
    withService { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val first = Event.Id("zq_flood")
      val _ = events.put(first, newPut("Flood", Event.TimeSpan())).getOrElse(fail("put"))
      val _ = events.put(first, newPut("Great Flood", Event.TimeSpan())).getOrElse(fail("put again"))
      val created = events.known(Set(first), Set.empty).getOrElse(fail("known"))
      assertEquals(created.keySet, Set(first))
      assertEquals(created(first).label, Event.Label("Great Flood"))
      val uid = created(first).uid.getOrElse(fail("no uid"))
      val renamed = Event.Id("zq_deluge")
      val _ = events.rename(from = first, to = renamed).getOrElse(fail("rename"))
      assertEquals(
        events.known(Set(first), Set.empty).map(_.view.mapValues(_.uid).toMap),
        Right(Map(renamed -> Some(uid)))
      )
      assertEquals(events.known(Set.empty, Set(uid)).map(_.keySet), Right(Set(renamed)))
      assertEquals(events.known(Set.empty, Set.empty), Right(Map.empty[Event.Id, Event.Labelled]))
      val _ = events.delete(renamed).getOrElse(fail("delete"))
      assertEquals(events.known(Set(first, renamed), Set(uid)), Right(Map.empty[Event.Id, Event.Labelled]))
    }

  test("delete cascades: children lose their parent, edges, aliases and corrections go"):
    withSeeded { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = events.delete(zzBattle.id).getOrElse(fail("delete battle"))
      val fire = events.get(zzFire.id).fold(problems => fail(problems.toString), identity).getOrElse(fail("fire"))
      assertEquals(fire.event.parentId, None)
      assertEquals(fire.parent, None)
      assertEquals(fire.edges, Vector.empty)
      val _ = events.delete(gvp.id).getOrElse(fail("delete eruption"))
      assertEquals(all(events, gvp.id), Vector.empty)
      assertEquals(events.aliasMap, Right(Map.empty[Event.Id, Event.Id]))
      assertEquals(events.correctionConflicts, Right(Vector.empty))
    }

  test("the correction conflicts are listed by target and field"):
    withRelations { events =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(
        events.correctionConflicts.map(_.map(_.id)),
        Right(Vector(Event.Correction.Id(3L), Event.Correction.Id(5L)))
      )
    }

object EventServiceContract:
  private[events] def sourceFilter: Event.Query.SourceFilter = new Event.Query.SourceFilter:
    def sourceKeys(filter: Event.Query.Filter, scope: Place.Scope)(using
        ReadTx
    ): Either[Problems, Option[Vector[Event.Citekey]]] =
      Right(sourceKeysOf(Event.Query(filter = filter, scope = scope)))

  private[events] def sourceKeysOf(query: Event.Query): Option[Vector[Event.Citekey]] =
    val filter = query.filter
    if filter.q.isEmpty && filter.tags.isEmpty && filter.places.isEmpty then None
    else
      Some(sourceTitles.toVector.sortBy(_._1).collect {
        case (key, (title, _))
            if filter.q.forall(q =>
              title.exists(t =>
                Event.SourceRef.Title
                  .rawOf(t)
                  .toLowerCase(Locale.ROOT)
                  .contains(Event.Query.Filter.Q.rawOf(q).toLowerCase(Locale.ROOT))
              )
            ) &&
              filter.tags.forall(t => Event.Query.Filter.Tags.rawOf(t).equalsIgnoreCase("oracle")) &&
              (filter.places.isEmpty || filter.places.exists(p =>
                val word = Event.Query.Filter.Places.rawOf(p).toLowerCase(Locale.ROOT)
                (key == "zzhill1990_battle" && (word == "zz_hill" || word == "zzhill")) ||
                (key == "zzvolc2004_ash" && word == "zzport")
              )) =>
          Event.Citekey.lifted(key)
      })

  private[events] def sourceTitles: Map[String, (Option[Event.SourceRef.Title], Option[Year])] = Map(
    "zzhill1990_battle" -> (Some(Event.SourceRef.Title.lifted("Battle of Zzhill, 1290 BCE")), Some(Year(1990L))),
    "zzvolc2004_ash" -> (Some(Event.SourceRef.Title.lifted("Ash over Zzport")), Some(Year(2004L)))
  )
