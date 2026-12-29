package com.histmersion
package domain.catalogue.evidence

import api.catalogue.events.Event as WireEvent
import api.catalogue.evidence.{Attestation as WireAttestation, EvidenceOperations}
import domain.catalogue.events.{CatalogueStanding, Event, EventsControllers, EventService}
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.places.{CatalogueState, Place, PlaceScopeService}
import domain.kernel.contribution.PluginContribution
import domain.kernel.creator.Creator
import domain.kernel.entity.Id as EntityId
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import kernel.boundary.text.Show.shown
import util.database.SharedState
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class EvidenceControllersSuite extends FunSuite:
  private given Creator = Creator.Unattributed(Creator.Surface.Rest)
  private def proximity: EventService.Proximity = EventService.Proximity(
    linksKm = EventService.Tolerance.Km.lifted(150.0),
    linksYears = EventService.Tolerance.Years.lifted(100L),
    findingsLimit = EventService.Limit.lifted(12),
    leadsKm = EventService.Tolerance.Km.lifted(300.0),
    leadsYears = EventService.Tolerance.Years.lifted(100L)
  )

  private def limits: EventsControllers.Limits = EventsControllers.Limits(
    pageSize = EventsControllers.Limits.PageSize(50),
    correctionsPageSize = EventsControllers.Limits.PageSize(50),
    maxPage = EventsControllers.Limits.MaxPage(500),
    fullSetMax = EventsControllers.Limits.FullSetMax(500),
    citingArticles = EventsControllers.Limits.CitingArticles(10),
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
  )

  private def controllers: EvidenceControllers = controllersOver(SharedState(CatalogueState.empty))

  private def controllersOver(state: SharedState[CatalogueState]): EvidenceControllers =
    val geometry = new Event.Geometry.Codec:
      def parse(document: Event.Geometry) = fail("no geometry in this suite")
      def outline(document: Event.Geometry, tolerance: EventService.GeoTolerance) =
        fail("no geometry in this suite")
      def point(at: Place.Point) = fail("no geometry in this suite")
    val events = EventsControllers(
      events = EventService.InMemory(
        state,
        geometry,
        proximity,
        Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        Ids(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), Random(29))
      ),
      placeScope = PlaceScopeService.InMemory(state),
      limits = limits,
      geometry = geometry,
      standing = CatalogueStanding(
        PluginContribution.Directory.of(installed = Map.empty, known = Map.empty),
        JobService.InMemory(
          SharedState(Map.empty[EntityId[Job], Job]),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          Ids(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), Random(37))
        ),
        CatalogueStanding.Registered.none
      ),
      citing = Event.ArticleRef.Citing.none
    )
    EvidenceControllers(
      attestations = AttestationService.InMemory(state),
      links = EventLinkService.InMemory(
        state,
        geometry,
        settings = Live.fixed(
          EventLinkService.Settings(
            weights = EventMatcher.Weights(
              km = EventMatcher.Weights.Km.lifted(150.0),
              years = EventMatcher.Weights.Years.lifted(100L),
              name = EventMatcher.Weights.Name.lifted(1.0),
              finding = EventMatcher.Weights.Finding.lifted(0.6),
              minScore = EventMatcher.Weights.MinScore.lifted(0.3),
              minNameChars = EventMatcher.Weights.MinNameChars.lifted(5),
              maxCandidates = EventMatcher.Weights.MaxCandidates.lifted(12),
              sourcesPerName = EventMatcher.Weights.SourcesPerName.lifted(50),
              nearFindingsLimit = EventMatcher.Weights.NearFindingsLimit.lifted(500)
            ),
            passageTimeoutMs = Passage.Source.Search.TimeoutMs.of(2000L)
          )
        )
      ),
      events = Live.fixed(events),
      limits = limits
    )

  private def unknownTarget(raw: String): Attestation.Problem.UnknownTarget =
    Attestation.Problem.UnknownTarget(
      Event.Malformed.lifted(raw),
      Attestation.TargetType.known.map(r => Event.Malformed.lifted(Attestation.TargetType.Raw.rawOf(r)))
    )

  test("an attestation target type outside the vocabulary is refused on list and put with UnknownTarget"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val bad: EvidenceOperations.TargetType = EvidenceOperations.TargetType("planet")
    val list: EvidenceOperations.ListInput = (None, Some(bad), None, None, None)
    assertEquals(controllers.list(list), Left(NonEmptyVector.one(unknownTarget("planet"))))
    val add = WireAttestation.Add(
      citekey = WireEvent.Citekey("zzvolc2004_ash"),
      targetType = WireAttestation.TargetType.lift.carried(bad),
      targetId = WireAttestation.TargetId("zz_battle"),
      quote = None,
      prefix = None,
      suffix = None,
      charStart = None,
      charEnd = None,
      chunkOrd = None,
      page = None,
      canvas = None,
      xywh = None,
      ctsUrn = None,
      note = None
    )
    assertEquals(controllers.put(add), Left(NonEmptyVector.one(unknownTarget("planet"))))

  test("list narrows by citekey, target type and target id, and pages"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    def attestation(
        id: Attestation.Id,
        citekey: Event.Citekey,
        targetType: Attestation.TargetType,
        targetId: Attestation.TargetId
    ): Attestation =
      Attestation(
        id = id,
        citekey = citekey,
        targetType = targetType,
        targetId = targetId,
        quote = None,
        prefix = None,
        suffix = None,
        charStart = None,
        charEnd = None,
        chunkOrd = None,
        page = None,
        canvas = None,
        xywh = None,
        ctsUrn = None,
        note = None
      )
    val seeded = Vector(
      attestation(
        Attestation.Id(1L),
        Event.Citekey("zzhill1990_battle"),
        Attestation.TargetType.Place,
        Attestation.TargetId("zz_hill")
      ),
      attestation(
        Attestation.Id(2L),
        Event.Citekey("zzhill1990_battle"),
        Attestation.TargetType.Place,
        Attestation.TargetId("zz_camp")
      ),
      attestation(
        Attestation.Id(3L),
        Event.Citekey("zzvolc2004_ash"),
        Attestation.TargetType.Event,
        Attestation.TargetId("zz_battle")
      )
    )
    val tested = controllersOver(SharedState(CatalogueState(attestations = seeded)))
    def listed(input: EvidenceOperations.ListInput) =
      tested.list(input).map(_.attestations.map(found => (found.citekey.shown, found.targetId.shown)).sorted)
    assertEquals(
      listed((Some(EvidenceOperations.Citekey("zzvolc2004_ash")), None, None, None, None)),
      Right(Vector("zzvolc2004_ash" -> "zz_battle"))
    )
    assertEquals(
      listed(
        (None, Some(EvidenceOperations.TargetType("place")), Some(EvidenceOperations.TargetId("zz_camp")), None, None)
      ),
      Right(Vector("zzhill1990_battle" -> "zz_camp"))
    )
    assertEquals(
      listed((None, Some(EvidenceOperations.TargetType("place")), None, None, None)).map(_.size),
      Right(2)
    )
    assertEquals(
      listed((None, None, None, Some(EvidenceOperations.Limit(1)), Some(EvidenceOperations.Offset(2)))).map(_.size),
      Right(1)
    )

  test("a known target type passes the boundary and lists"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val ok: EvidenceOperations.TargetType = EvidenceOperations.TargetType("event")
    val list: EvidenceOperations.ListInput = (None, Some(ok), None, None, None)
    assertEquals(controllers.list(list).map(_.total), Right(WireAttestation.Page.Total(0)))
