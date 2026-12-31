package com.histmersion
package server

import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.data.CatalogueProtocol
import domain.catalogue.events.{
  Event,
  EventExchange,
  EventImportService,
  EventMerge,
  EventReadService,
  EventService,
  GeometryCodec,
  PostgresEventExchange,
  PostgresEventImportRepository,
  PostgresEventRepository
}
import domain.catalogue.evidence.{
  Attestation,
  AttestationExchange,
  AttestationService,
  EventLinkService,
  PostgresAttestationRepository,
  PostgresEventLinkRepository
}
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.exchange.{CatalogueAuxiliary, CatalogueExchange, PostgresCatalogueAuxiliary}
import domain.catalogue.gazetteer.{Gazetteer, GazetteerService, Geocode, PostgresGazetteerRepository}
import domain.catalogue.periods.{
  Dataset,
  HistoricalPeriod,
  PeriodExchange,
  PeriodService,
  PostgresPeriodExchange,
  PostgresPeriodRepository
}
import domain.catalogue.places.{
  CatalogueState,
  Place,
  PlaceExchange,
  PlaceScopeService,
  PlaceService,
  PostgresPlaceExchange,
  PostgresPlaceRepository,
  PostgresPlaceScopeRepository
}
import domain.catalogue.stored.exchange.{AttestationLine, CatalogueLine, EventLine, PeriodLine, PlaceLine}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.{Citekey, LibraryState}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.citations.exchange.{CitationExchange, PostgresCitationExchange}
import domain.library.exchange.LibraryExchange
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.sources.{Body, Passages, PostgresSourceRepository, Put, Samples, Source, SourceService}
import domain.library.sources.exchange.{PostgresSourceExchange, SourceExchange}
import domain.media.assets.{IdentityService, IdentityStore}
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchState}
import kernel.Newtype
import util.data.exchange.{Bundle, BundleEncoding, Carried, Entry, History, Kind, ManifestEncoding, Span}
import util.data.registry.Registry
import util.database.{DatabaseSettings, Instance, Schema, SharedMemory, SharedState, SharedTransactor, TestDatabase}
import util.identity.{
  Alias,
  IdentityExchange,
  Origin,
  OriginService,
  PostgresAliasHistory,
  PostgresIdentityExchange,
  PostgresRecordRepository,
  Record,
  RecordService
}
import util.runtime.Live
import util.storage.{Files, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*
import munit.{Assertions, FunSuite}

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

object CatalogueContributionSuite extends Assertions:
  private[server] enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  final private[server] case class World(
      sources: SourceService,
      places: PlaceService,
      events: EventService,
      attestations: AttestationService,
      links: EventLinkService,
      imports: EventImportService,
      gazetteer: GazetteerService,
      periods: PeriodService,
      scope: PlaceScopeService,
      siteTypes: SiteTypes,
      carried: CatalogueExchange^,
      transaction: SharedTransactor,
      planning: Option[SharedState[Unit]],
      library: LibraryExchange^,
      historical: Historical^,
      identities: IdentityExchange,
      eventRecords: EventExchange,
      postgres: Option[Transactor & SharedTransactor],
      database: Option[DatabaseSettings],
      rebinding: Rebinding
  )

  final private[server] case class Historical(names: HistoryNames^, goals: GoalService, queue: QueueService)
      extends SharedCapability

  final private[server] case class Writers(
      sources: SourceService,
      places: PlaceService,
      events: EventService,
      attestations: AttestationService,
      links: EventLinkService,
      periods: PeriodService
  )

  private[server] trait Rebinding extends SharedCapability:
    def at(site: SourceService.Site): Writers^

  private[server] trait SiteTypes extends SharedCapability:
    def apply(values: Vector[CatalogueAuxiliary.SiteType]): Either[Problems, Unit]

  private def right[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private[server] def fixture[A](
      twin: Twin,
      sourceSite: SourceService.Site,
      suite: String = "m8_catalogue_contribution",
      creation: Option[Clock] = None
  )(use: World^ => A): A =
    val site = Carried.Site(sourceSite.clock, sourceSite.ids, sourceSite.origin)
    val periodSite =
      PeriodService.Site(sourceSite.clock, Some(PeriodService.Site.Identity(sourceSite.ids, sourceSite.origin)))
    val gazetteerSite = GazetteerService.Site(
      Geocode.PlaceholderMin(1),
      Gazetteer.WindowYears(100),
      Set.empty,
      GazetteerService.BatchSize(10)
    )
    def passage(sources: SourceService): Passage.Source = new Passage.Source:
      def canonical(key: Event.Citekey)(using ReadTx): Either[Problems, Option[Event.Citekey]] =
        Citekey.lift
          .parsed(key)
          .toOption
          .fold[Either[Problems, Option[Event.Citekey]]](Right(None))(label =>
            sources.current(label).map(_.map(Event.Citekey.lift.carried(_)))
          )
      def naming(name: Passage.Source.Name, limit: Passage.Source.Limit)(using
          ReadTx
      ): Either[Problems, Vector[Event.Citekey]] =
        sources.citekeys.flatMap { keys =>
          val found = keys.map { key =>
            sources
              .passages(
                key,
                Passages.Asked(
                  Passages.Query.lift.carried(name),
                  Passages.Form.Literal,
                  Some(Passages.Count(1)),
                  None
                )
              )
              .map(value => Option.when(value.shown.nonEmpty)(Event.Citekey.lift.carried(key)))
          }
          found
            .collectFirst { case Left(problems) => problems }
            .toLeft(
              Count.first(limit, found.flatMap(_.toOption.flatten))
            )
        }
      def find(key: Event.Citekey, search: Passage.Source.Search)(using ReadTx): Either[Problems, Vector[Passage]] =
        Citekey.lift.parsed(key).toOption.fold[Either[Problems, Vector[Passage]]](Right(Vector.empty)) { key =>
          sources
            .passages(
              key,
              Passages.Asked(
                Passages.Query.lift.carried(search.query),
                search.regex match
                  case Passage.Source.Search.Regex.Pattern => Passages.Form.Pattern
                  case Passage.Source.Search.Regex.Literal => Passages.Form.Literal,
                Some(Passages.Count.lift.carried(search.limit)),
                Some(Body.Length.lift.carried(search.context))
              )
            )
            .map(
              _.shown.map(value =>
                Passage(
                  Passage.Offset.lift.carried(value.from),
                  Passage.Text.lift.carried(value.text),
                  value.spans.map(span =>
                    Passage.Match(
                      Passage.Match.Start.lift.carried(span.start),
                      Passage.Match.End.lift.carried(span.end)
                    )
                  )
                )
              )
            )
        }
    twin match
      case Twin.Memory =>
        val memory = SharedMemory()
        val state = memory.cell(CatalogueState.empty)
        val periodState = memory.cell(PeriodService.State(Vector.empty, Map.empty))
        val library = memory.cell(LibraryState.empty)
        val sources = SourceService.InMemory(library, sourceSite)
        val identityState = memory.cell(IdentityExchange.State.empty)
        val identity = IdentityExchange.InMemory(identityState)
        val goals = GoalService.InMemory(memory.cell(GoalService.State.empty), identity, site)
        val queue = QueueService.InMemory(memory.cell(Vector.empty), site)
        val historical = Historical(
          HistoryNames(
            CatalogueExchange.Memory(),
            sources,
            FindingExchange.InMemory(library),
            ArticleService.InMemory(memory.cell(ResearchState.empty)),
            PlaceExchange.InMemory(state),
            PeriodExchange.InMemory(periodState),
            EventExchange.InMemory(state),
            IdentityService.InMemory(library, Source.Media()),
            goals,
            queue,
            Alias.History.InMemory(identityState),
            Live.fixed(
              History.Settings(
                listLimit = Bundle.PageSize(50),
                ledgerLimit = Bundle.PageSize(200),
                History.Characters(60)
              )
            )
          ),
          goals,
          queue
        )
        val passages = passage(sources)
        val findings = new Event.FindingRef.Source:
          def located: Either[Problems, Vector[Event.FindingRef.Located]] =
            sources.citekeys.flatMap { keys =>
              val found = keys.map(sources.findings)
              found
                .collectFirst { case Left(problems) => problems }
                .toLeft(
                  found
                    .flatMap(_.toOption.toVector.flatten)
                    .map(value =>
                      value
                        .into[Event.FindingRef.Located]
                        .withFieldComputed(_.id, value => Event.FindingRef.Id.lift.carried(value.id))
                        .withFieldComputed(_.citekey, value => Event.Citekey.lift.carried(value.citekey))
                        .withFieldComputed(_.claim, value => Event.FindingRef.Claim.lift.carried(value.claim))
                        .withFieldComputed(
                          _.point,
                          _.point.map(point =>
                            Place.Point(
                              Place.Lat.lift.carried(point.latitude),
                              Place.Lon.lift.carried(point.longitude)
                            )
                          )
                        )
                        .withFieldComputed(
                          _.period,
                          value =>
                            Place.Period(
                              start = value.period.map(_.start),
                              end = value.period.map(_.end)
                            )
                        )
                        .transform
                    )
                )
            }
        val lookup = new AttestationService.Sources:
          def canonical(key: Event.Citekey): Either[Problems, Option[Event.Citekey]] =
            Citekey.lift
              .parsed(key)
              .toOption
              .fold[Either[Problems, Option[Event.Citekey]]](Right(None))(label =>
                sources.current(label).map(_.map(Event.Citekey.lift.carried(_)))
              )
        val carried = CatalogueExchange(
          CatalogueExchange.Memory(),
          PlaceExchange.InMemory(state),
          PeriodExchange.InMemory(periodState),
          EventExchange.InMemory(state),
          AttestationExchange.InMemory(state),
          CatalogueAuxiliary.InMemory(state, GeometryCodec(), GazetteerService.ToleranceKm(10.0)),
          BundleWiring.catalogueReferences(sources),
          Bundle.PageSize(1),
          BundleEncoding.withManifests(ManifestEncoding())
        )
        use(
          World(
            sources,
            PlaceService.InMemory(
              state,
              GeometryCodec(),
              GazetteerService.ToleranceKm(10.0),
              exchange = Some(site),
              candidates = Place.Search.Candidates(200),
              identities = Some(identity)
            ),
            EventService.InMemory(
              state,
              GeometryCodec(),
              TestCatalogueDefaults.proximity,
              sourceSite.clock,
              sourceSite.ids,
              exchange = Some(site),
              identities = Some(identity)
            ),
            AttestationService.InMemory(state, Some(lookup), Some(site), creation),
            EventLinkService.InMemory(
              state,
              GeometryCodec(),
              naming = name => right(passages.naming(name, Passage.Source.Limit(100))(using new ReadTx {})),
              find = (key, search) => right(passages.find(key, search)(using new ReadTx {})),
              settings = Live.fixed(TestLibraryDefaults.linkSettings),
              exchange = Some(site),
              findings = Some(findings),
              canonical = key => right(lookup.canonical(key))
            ),
            EventImportService
              .InMemory(state, GeometryCodec(), sourceSite.clock, sourceSite.ids, Vector.empty, Some(site)),
            GazetteerService.InMemory(state, gazetteerSite, Some(site)),
            PeriodService.InMemory(periodState, Some(periodSite)),
            PlaceScopeService.InMemory(state),
            new SiteTypes:
              def apply(values: Vector[CatalogueAuxiliary.SiteType]): Either[Problems, Unit] =
                CatalogueAuxiliary
                  .InMemory(state, GeometryCodec(), GazetteerService.ToleranceKm(10.0))
                  .setSiteTypes(values, Bundle.Time.now(sourceSite.clock))(using new WriteTx {})
            ,
            carried,
            memory,
            Some(memory.cell(())),
            LibraryExchange.inMemory(
              library,
              AssessmentService.InMemory(memory.cell(AssessmentService.State.empty), sources, sourceSite.clock),
              Files.inMemory(Location.IngestOriginals),
              BundleEncoding.withManifests(ManifestEncoding()),
              Bundle.PageSize(1),
              Bundle.Chunk(128),
              sourceSite.chunk
            ),
            historical,
            identity,
            EventExchange.InMemory(state),
            None,
            None,
            new Rebinding:
              def at(active: SourceService.Site): Writers^ =
                val location = Carried.Site(active.clock, active.ids, active.origin)
                Writers(
                  SourceService.InMemory(library, active),
                  PlaceService.InMemory(
                    state,
                    GeometryCodec(),
                    GazetteerService.ToleranceKm(10.0),
                    exchange = Some(location),
                    candidates = Place.Search.Candidates(200),
                    identities = Some(identity)
                  ),
                  EventService.InMemory(
                    state,
                    GeometryCodec(),
                    TestCatalogueDefaults.proximity,
                    active.clock,
                    active.ids,
                    exchange = Some(location),
                    identities = Some(identity)
                  ),
                  AttestationService.InMemory(state, Some(lookup), Some(location), creation),
                  EventLinkService.InMemory(
                    state,
                    GeometryCodec(),
                    naming = name => right(passages.naming(name, Passage.Source.Limit(100))(using new ReadTx {})),
                    find = (key, search) => right(passages.find(key, search)(using new ReadTx {})),
                    settings = Live.fixed(TestLibraryDefaults.linkSettings),
                    exchange = Some(location),
                    findings = Some(findings),
                    canonical = key => right(lookup.canonical(key))
                  ),
                  PeriodService.InMemory(
                    periodState,
                    Some(PeriodService.Site(active.clock, Some(PeriodService.Site.Identity(active.ids, active.origin))))
                  )
                )
          )
        )
      case Twin.Postgres =>
        TestDatabase.scratch(suite, collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("catalogue-contribution")) { database =>
            val _ = right(database.migrate())
            val sources =
              SourceService(database.transactor, PostgresSourceRepository(), sourceSite, Source.Referrer.Registry.none)
            val eventRepository = PostgresEventRepository(
              Vector.empty,
              linksKm = TestCatalogueDefaults.proximity.linksKm,
              linksYears = TestCatalogueDefaults.proximity.linksYears,
              TestCatalogueDefaults.proximity.findingsLimit,
              leadsKm = TestCatalogueDefaults.proximity.leadsKm,
              leadsYears = TestCatalogueDefaults.proximity.leadsYears,
              Some(site)
            )
            val evidenceRepository = PostgresAttestationRepository(Some(site), creation)
            use(
              World(
                sources,
                PlaceService(
                  database.transactor,
                  PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0), Some(site)),
                  PlaceService.Site(Year(1800L), Place.Search.Candidates(200))
                ),
                EventService(
                  database.transactor,
                  eventRepository,
                  Event.Query.SourceFilter.none,
                  Vector.empty,
                  GeometryCodec(),
                  sourceSite.clock
                ),
                AttestationService(database.transactor, evidenceRepository, passage(sources)),
                EventLinkService(
                  database.transactor,
                  PostgresEventLinkRepository(EventReadService(database.transactor, eventRepository), Some(site)),
                  passage(sources),
                  Live.fixed(TestLibraryDefaults.linkSettings),
                  evidenceRepository,
                  Event.Query.SourceFilter.none
                ),
                EventImportService(
                  database.transactor,
                  PostgresEventImportRepository(eventRepository, Some(site)),
                  GeometryCodec(),
                  sourceSite.clock
                ),
                GazetteerService(database.transactor, PostgresGazetteerRepository(Some(site)), gazetteerSite),
                PeriodService(database.transactor, PostgresPeriodRepository(), periodSite),
                PlaceScopeService(database.transactor, PostgresPlaceScopeRepository()),
                new SiteTypes:
                  def apply(values: Vector[CatalogueAuxiliary.SiteType]): Either[Problems, Unit] =
                    database.transactor.write(
                      PostgresCatalogueAuxiliary(GazetteerService.ToleranceKm(10.0))
                        .setSiteTypes(values, Bundle.Time.now(sourceSite.clock))
                    )
                ,
                BundleWiring.catalogue(
                  database.transactor,
                  database.transactor,
                  sources,
                  Bundle.PageSize(1),
                  GazetteerService.ToleranceKm(10.0)
                ),
                database.transactor,
                None,
                LibraryExchange(
                  database.transactor,
                  SourceExchange(PostgresSourceExchange()),
                  FindingExchange(PostgresFindingExchange()),
                  CitationExchange(PostgresCitationExchange()),
                  AssessmentService(database.transactor, PostgresAssessmentRepository(), sourceSite.clock),
                  Files.inMemory(Location.IngestOriginals),
                  BundleEncoding.withManifests(ManifestEncoding()),
                  Bundle.PageSize(1),
                  Bundle.Chunk(128),
                  sourceSite.chunk
                ),
                Historical(
                  HistoryNames(
                    CatalogueExchange.Database(database.transactor, database.transactor),
                    sources,
                    FindingExchange(PostgresFindingExchange()),
                    ArticleService(database.transactor, PostgresArticleRepository()),
                    PlaceExchange(PostgresPlaceExchange()),
                    PeriodExchange(PostgresPeriodExchange()),
                    EventExchange(PostgresEventExchange()),
                    IdentityService(
                      database.transactor,
                      IdentityStore(),
                      RecordService(database.transactor, PostgresRecordRepository())
                    ),
                    GoalService(database.transactor, PostgresGoalRepository()),
                    QueueService(database.transactor, PostgresQueueRepository(), site),
                    Alias.History(database.transactor, PostgresAliasHistory()),
                    Live.fixed(
                      History.Settings(
                        listLimit = Bundle.PageSize(50),
                        ledgerLimit = Bundle.PageSize(200),
                        History.Characters(60)
                      )
                    )
                  ),
                  GoalService(database.transactor, PostgresGoalRepository()),
                  QueueService(database.transactor, PostgresQueueRepository(), site)
                ),
                IdentityExchange(database.transactor, PostgresIdentityExchange()),
                EventExchange(PostgresEventExchange()),
                Some(database.transactor),
                Some(settings),
                new Rebinding:
                  def at(active: SourceService.Site): Writers^ =
                    val location = Carried.Site(active.clock, active.ids, active.origin)
                    val sources = SourceService(
                      database.transactor,
                      PostgresSourceRepository(),
                      active,
                      Source.Referrer.Registry.none
                    )
                    val events = PostgresEventRepository(
                      Vector.empty,
                      linksKm = TestCatalogueDefaults.proximity.linksKm,
                      linksYears = TestCatalogueDefaults.proximity.linksYears,
                      TestCatalogueDefaults.proximity.findingsLimit,
                      leadsKm = TestCatalogueDefaults.proximity.leadsKm,
                      leadsYears = TestCatalogueDefaults.proximity.leadsYears,
                      Some(location)
                    )
                    val evidence = PostgresAttestationRepository(Some(location), creation)
                    Writers(
                      sources,
                      PlaceService(
                        database.transactor,
                        PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0), Some(location)),
                        PlaceService.Site(Year(1800L), Place.Search.Candidates(200))
                      ),
                      EventService(
                        database.transactor,
                        events,
                        Event.Query.SourceFilter.none,
                        Vector.empty,
                        GeometryCodec(),
                        active.clock
                      ),
                      AttestationService(database.transactor, evidence, passage(sources)),
                      EventLinkService(
                        database.transactor,
                        PostgresEventLinkRepository(EventReadService(database.transactor, events), Some(location)),
                        passage(sources),
                        Live.fixed(TestLibraryDefaults.linkSettings),
                        evidence,
                        Event.Query.SourceFilter.none
                      ),
                      PeriodService(
                        database.transactor,
                        PostgresPeriodRepository(),
                        PeriodService.Site(active.clock, Some(PeriodService.Site.Identity(active.ids, active.origin)))
                      )
                    )
              )
            )
          }
        }

  private[server] def rows(carried: Carried, entry: Entry.Name, scope: Bundle.Scope): Vector[Bundle.Row] =
    var after = Option.empty[Bundle.Cursor]
    var ended = false
    val found = Vector.newBuilder[Bundle.Row]
    while !ended do
      val page = right(carried.page(entry, scope, after, Bundle.PageSize(1)))
      found ++= page.rows
      after = page.next
      ended = after.isEmpty
    found.result()

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))

  private object Count extends Newtype[Int, Pure]:
    def first[A](limit: Passage.Source.Limit, values: Vector[A]): Vector[A] = values.take(unwrap(lift.carried(limit)))

final class CatalogueContributionSuite extends FunSuite:
  import CatalogueContributionSuite.*

  private def put: Put = Samples.bare
    .into[Put]
    .withFieldComputed(_.status, value => Some(value.status))
    .withFieldConst(_.body, Some(Body.Text("the south gate")))
    .withFieldConst(_.findings, Vector.empty)
    .withFieldConst(_.edges, Vector.empty)
    .transform

  Twin.values.foreach { twin =>
    test(s"${twin.label}: exchange removal deletes an event and detaches its children idempotently"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, Samples.site, s"catalogue_exchange_removed_${twin.label}") { world =>
        val parent = Event.Id("removed-parent")
        val child = Event.Id("retained-child")
        val input = Event.Put(
          Event.Label("A parent"),
          Event.Kind("battle"),
          Event.TimeSpan(notBefore = Some(Year(-1300L)), beginBy = None, endFrom = None, notAfter = None),
          Event.Historicity("attested"),
          geometry = None,
          placeId = None,
          parentId = None,
          description = None,
          citekey = None,
          scale = None,
          datings = Vector.empty,
          edges = Vector.empty,
          participants = Vector.empty
        )
        val _ = right(world.events.put(parent, input))
        val _ = right(world.events.put(child, input.modify(_.parentId).setTo(Some(parent))))
        val before = rows(world.carried, Kind.Event.entry, Bundle.Scope(None))
          .map(row => readFromString[EventLine](Text.raw(row.payload)))
        val uid = before.find(_.id == parent).getOrElse(fail("missing parent")).uid
        def removed(): Unit =
          val result = world.postgres match
            case Some(database) => database.write(world.eventRecords.removed(uid))
            case None           => world.eventRecords.removed(uid)(using new WriteTx {})
          right(result)
        removed()
        removed()
        val after = rows(world.carried, Kind.Event.entry, Bundle.Scope(None))
          .map(row => readFromString[EventLine](Text.raw(row.payload)))
        assertEquals(after.map(_.id), Vector(child))
        assertEquals(after.flatMap(_.parentUid), Vector.empty)
      }

    test(s"${twin.label}: a local place or event deletion leaves a tombstone with its uid and origin"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, Samples.site, s"catalogue_local_burial_${twin.label}") { world =>
        Vector(
          (Place.Id("zz_ruin"), Place.Label("A ruin"), Place.Lon(34d)),
          (Place.Id("zz_mound"), Place.Label("A mound"), Place.Lon(35d)),
          (Place.Id("zz_hill"), Place.Label("A hill"), Place.Lon(36d))
        ).foreach { (id, label, lon) =>
          val _ = right(
            world.places.add(
              Place.Add(
                id,
                label,
                Place.Kind("site"),
                Place.Point(lat = Place.Lat(40d), lon = lon),
                Place.Source("fixture"),
                Vector.empty,
                None,
                None
              )
            )
          )
        }
        val omen = Event.Put(
          Event.Label("An omen"),
          Event.Kind("omen"),
          Event.TimeSpan(notBefore = Some(Year(-1300L)), beginBy = None, endFrom = None, notAfter = None),
          Event.Historicity("attested"),
          geometry = None,
          placeId = None,
          parentId = None,
          description = None,
          citekey = None,
          scale = None,
          datings = Vector.empty,
          edges = Vector.empty,
          participants = Vector.empty
        )
        val _ = right(world.events.put(Event.Id("zz_omen"), omen))
        val places = rows(world.carried, Kind.Place.entry, Bundle.Scope(None))
          .map(row => readFromString[PlaceLine](Text.raw(row.payload)))
        val events = rows(world.carried, Kind.Event.entry, Bundle.Scope(None))
          .map(row => readFromString[EventLine](Text.raw(row.payload)))
        assertEquals(right(world.identities.snapshot(None)).tombstones, Vector.empty)
        val _ = right(world.events.delete(Event.Id("zz_omen")))
        val _ = right(world.places.remove(Place.Id("zz_ruin"), None))
        val _ = right(world.places.merge(from = Place.Id("zz_mound"), into = Place.Id("zz_hill")))
        val expected = places
          .filter(line => line.id != Place.Id("zz_hill"))
          .map(line => (line.uid, Kind.Place.record, line.origin)) ++ events.map(line =>
          (line.uid, Kind.Event.record, line.origin)
        )
        assertEquals(expected.size, 3)
        assertEquals(
          right(world.identities.snapshot(None)).tombstones
            .map(value => (value.record, value.kind, value.origin))
            .toSet,
          expected.toSet
        )
      }

    test(s"${twin.label}: an imported event under a new id follows its rename with its evidence and alias"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, Samples.site, s"catalogue_import_rename_${twin.label}") { world =>
        val source = Citekey("zzrename2000_gate")
        val _ = right(world.sources.put(source, put, summon[Creator]))
        val siege = Event.Put(
          Event.Label("A siege"),
          Event.Kind("siege"),
          Event.TimeSpan(notBefore = Some(Year(-1300L)), beginBy = None, endFrom = None, notAfter = None),
          Event.Historicity("attested"),
          geometry = None,
          placeId = None,
          parentId = None,
          description = None,
          citekey = None,
          scale = None,
          datings = Vector.empty,
          edges = Vector.empty,
          participants = Vector.empty
        )
        val _ = right(world.events.put(Event.Id("zz_before"), siege))
        val _ = right(
          world.attestations.add(
            Attestation.Add(
              Event.Citekey.lift.carried(source),
              Attestation.TargetType.Event,
              Attestation.TargetId("zz_before"),
              quote = Some(Attestation.Quote("south gate"))
            )
          )
        )
        val recorded = right(world.postgres match
          case Some(database) =>
            database.read(world.eventRecords.records(Bundle.Scope(None), None, Bundle.PageSize(10)))
          case None =>
            world.eventRecords.records(Bundle.Scope(None), None, Bundle.PageSize(10))(using new ReadTx {}))
        val moved = recorded
          .find(_.event.id == Event.Id("zz_before"))
          .getOrElse(fail("no event"))
          .modify(_.event.id)
          .setTo(Event.Id("zz_after"))
        val at = Bundle.Time.now(Samples.site.clock)
        right(world.postgres match
          case Some(database) => database.write(world.eventRecords.imported(Vector(moved), at))
          case None           => world.eventRecords.imported(Vector(moved), at)(using new WriteTx {}))
        val events = rows(world.carried, Kind.Event.entry, Bundle.Scope(None))
          .map(row => readFromString[EventLine](Text.raw(row.payload)))
        assertEquals(events.map(line => line.id -> line.uid), Vector(Event.Id("zz_after") -> moved.mark.uid))
        val evidence = rows(world.carried, Kind.Attestation.entry, Bundle.Scope(None))
          .map(row => readFromString[AttestationLine](Text.raw(row.payload)))
        assertEquals(evidence.map(_.targetId), Vector(Attestation.TargetId("zz_after")))
        assertEquals(right(world.events.aliasMap).get(Event.Id("zz_before")), Some(Event.Id("zz_after")))
      }

    test(s"${twin.label}: catalogue bindings carry real evidence and retain decided candidates in since exports"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
      val clock = new Clock:
        def instant(): Instant = moment.get()
        def getZone(): ZoneId = ZoneOffset.UTC
        override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
      fixture(twin, Samples.site.modify(_.clock).setTo(clock)) { world =>
        val key = Citekey("catalogue2000_a")
        val source = right(world.sources.put(key, put, summon[Creator]))
        val id = Event.Id("battle")
        val input = Event.Put(
          Event.Label("The battle"),
          Event.Kind("battle"),
          Event.TimeSpan(notBefore = Some(Year(-1300L)), beginBy = None, endFrom = None, notAfter = Some(Year(-1290L))),
          Event.Historicity("attested"),
          None,
          None,
          None,
          None,
          Some(Event.Citekey.lift.carried(key)),
          None,
          Vector.empty,
          Vector.empty,
          Vector.empty
        )
        val _ = right(world.events.put(id, input))
        val attested = right(
          world.attestations.add(
            Attestation.Add(
              Event.Citekey.lift.carried(key),
              Attestation.TargetType.Event,
              Attestation.TargetId.lift.carried(id),
              quote = Some(Attestation.Quote("the south gate"))
            )
          )
        )
        val candidate = Event.Candidate(
          id,
          Event.Citekey.lift.carried(key),
          Event.Candidate.Score(0.7),
          Event.Candidate.Status.Proposed,
          Vector.empty,
          Vector.empty,
          Vector.empty,
          None
        )
        val _ = right(world.links.save(id, Vector(candidate)))
        assert(right(world.links.checked(id)))
        val evidence = rows(world.carried, Kind.Attestation.entry, Bundle.Scope(None))
          .map(row => readFromString[AttestationLine](Text.raw(row.payload)))
        val events = rows(world.carried, Kind.Event.entry, Bundle.Scope(None))
          .map(row => readFromString[EventLine](Text.raw(row.payload)))
        assertEquals(evidence.map(_.sourceUid), Vector(source.uid))
        assertEquals(evidence.flatMap(_.targetUid), events.map(_.uid))
        val cutoff = right(world.carried.metadata(Bundle.Scope(None))).asOf.get
        assertEquals(
          rows(world.carried, Entry.Name("entities/event-candidates.ndjson"), Bundle.Scope(Some(cutoff))),
          Vector.empty
        )
        val _ = right(world.links.setStatus(id, Event.Citekey.lift.carried(key), Event.Candidate.Status.Rejected))
        assertEquals(
          rows(world.carried, Entry.Name("entities/event-candidates.ndjson"), Bundle.Scope(Some(cutoff))).size,
          1
        )
        val _ = moment.updateAndGet(_.plusSeconds(1L))
        val _ =
          right(world.attestations.patch(attested.id, Attestation.Patch(note = Some(Attestation.Note("patched")))))
        val changed = rows(world.carried, Kind.Attestation.entry, Bundle.Scope(Some(cutoff)))
          .map(row => readFromString[AttestationLine](Text.raw(row.payload)))
        assertEquals(changed.map(_.uid), evidence.map(_.uid))
        assertEquals(changed.map(_.createdAt), evidence.map(_.createdAt))
        val _ = right(world.events.rename(from = id, Event.Id("renamed")))
        val aliases = rows(world.carried, Entry.Name("entities/event-aliases.ndjson"), Bundle.Scope(None))
          .map(row => readFromString[CatalogueLine.EventAlias](Text.raw(row.payload)))
        assertEquals(aliases.map(_.eventUid), events.map(_.uid))
        assertEquals(rows(world.carried, Entry.Name("entities/event-candidates.ndjson"), Bundle.Scope(None)).size, 1)
        assertEquals(rows(world.carried, Entry.Name("entities/event-checks.ndjson"), Bundle.Scope(None)).size, 1)
        assertEquals(world.carried.entries, CatalogueProtocol.contribution.carried)
        val registry =
          Registry.from(Vector(CatalogueProtocol.contribution)).fold(problem => fail(problem.toString), identity)
        val origins =
          OriginService.InMemory(Some(Origin(source.origin, None, Record.Time.lift.carried(source.updated))))
        val contributed =
          BundleWiring.source(registry, Vector(world.carried), origins, Schema.Version("116"), Bundle.PageSize(1))
        assert(contributed.metadata(Bundle.Scope(None)).isRight)
        assert(contributed.page(Kind.Event.entry, Bundle.Scope(None), None, Bundle.PageSize(1)).isRight)
        world.carried.entries.foreach { entry =>
          rows(world.carried, entry.name, Bundle.Scope(None)).foreach(row =>
            assert(world.carried.checked(entry, row.payload, Bundle.File.Lines(1)).isRight)
          )
        }
      }
    test(s"${twin.label}: catalogue records, corrections, periods and place aliases survive owner writes"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      fixture(twin, Samples.site) { world =>
        val place = Place.Add(
          Place.Id("old_site"),
          Place.Label("A site"),
          Place.Kind("site"),
          Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.6)),
          Place.Source("survey"),
          Vector.empty,
          None,
          None
        )
        val _ = right(world.places.add(place))
        val original = rows(world.carried, Kind.Place.entry, Bundle.Scope(None)).map(row =>
          readFromString[PlaceLine](Text.raw(row.payload))
        )
        assertEquals(original.map(_.period), Vector(Some(PeriodLine.Range(start = None, end = None))))
        val _ = right(world.places.rename(from = place.id, Place.Id("new_site")))
        val aliases = rows(world.carried, Entry.Name("entities/place-aliases.ndjson"), Bundle.Scope(None))
          .map(row => readFromString[CatalogueLine.PlaceAlias](Text.raw(row.payload)))
        assertEquals(aliases.map(_.placeUid), original.map(_.uid))
        val classified = CatalogueAuxiliary.SiteType(
          Place.Id("new_site"),
          Some(Place.Entry.SiteType("Q839954")),
          Some(Bundle.Time.now(Samples.site.clock))
        )
        val _ = right(world.siteTypes(Vector(classified)))
        val types = rows(world.carried, Entry.Name("entities/site-types.ndjson"), Bundle.Scope(None))
          .map(row => readFromString[CatalogueLine.SiteType](Text.raw(row.payload)))
        assertEquals(types.map(_.value), Vector(classified.value))
        assertEquals(
          rows(world.carried, Entry.Name("entities/site-types.ndjson"), Bundle.Scope(classified.checkedAt)),
          Vector.empty
        )
        val period = HistoricalPeriod(
          HistoricalPeriod.Id("open"),
          HistoricalPeriod.Label("Open range"),
          None,
          right(Span.from(start = None, end = Some(Year(-1100L)))),
          None,
          None,
          None
        )
        val _ = right(world.periods.write(Vector(period), Dataset.Local))
        val periods = rows(world.carried, Kind.Period.entry, Bundle.Scope(None)).map(row =>
          readFromString[PeriodLine](Text.raw(row.payload))
        )
        assertEquals(periods.map(_.period.flatMap(_.start)), Vector(None))
        assertEquals(periods.map(_.period.flatMap(_.end)), Vector(Some(Year(-1100L))))
        val record = Event.CatalogueRecord(
          provider = Event.Catalogue("gvp"),
          providerId = Event.CatalogueRecord.ProviderId("fixture"),
          url = None,
          label = Event.Label("An eruption"),
          kind = Event.Kind("eruption"),
          timeSpan = Event
            .TimeSpan(notBefore = Some(Year(-1624L)), beginBy = None, endFrom = None, notAfter = Some(Year(-1596L))),
          central = Some(Event.Central(-1610L)),
          plusMinus = Some(Event.PlusMinus(14L)),
          datingMethod = None,
          lat = Some(Place.Lat(36.404)),
          lon = Some(Place.Lon(25.396)),
          vei = Some(Event.CatalogueRecord.Vei(7)),
          magnitude = None,
          deaths = None,
          historicity = Event.Historicity("attested"),
          description = None,
          names = Vector(Event.Names("An eruption")),
          wikidata = None,
          group = None,
          raw = None
        )
        val _ = right(
          world.imports
            .save(Vector(record -> EventMerge.Placement.New(record.eventId, EventMerge.Rationale.Fresh)), None)
        )
        val _ =
          right(
            world.events.patch(
              record.eventId,
              Event.Patch(
                label = Some(Event.Label("A corrected eruption")),
                kind = None,
                timeSpan = Some(record.timeSpan.modify(_.notBefore).setTo(Some(Year(-1620L)))),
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
            )
          )
        val catalogues = rows(world.carried, Entry.Name("entities/event-catalogue.ndjson"), Bundle.Scope(None))
          .map(row => readFromString[CatalogueLine.Catalogue](Text.raw(row.payload)))
        val corrections = rows(world.carried, Entry.Name("entities/corrections.ndjson"), Bundle.Scope(None))
          .map(row => readFromString[CatalogueLine.Correction](Text.raw(row.payload)))
        assertEquals(catalogues.map(_.providerId), Vector(record.providerId))
        assertEquals(
          corrections.map(_.field),
          Vector(Event.Correction.Field.Label.wire, Event.Correction.Field.TimeSpan.wire)
        )
        assertEquals(corrections.flatMap(_.eventUid).distinct, catalogues.map(_.eventUid))
        val span = corrections.find(_.field == Event.Correction.Field.TimeSpan.wire).get
        assertEquals(
          span.value.asString,
          Some("""{"beginBy": null, "endFrom": null, "notAfter": -1596, "notBefore": -1620}""")
        )
        assertEquals(
          span.upstreamValue.asString,
          Some("""{"beginBy": null, "endFrom": null, "notAfter": -1596, "notBefore": -1624}""")
        )
        val revised = record.modify(_.label).setTo(Event.Label("A newly revised eruption"))
        val _ = right(
          world.imports.save(
            Vector(revised -> EventMerge.Placement.Existing(record.eventId, EventMerge.Rationale.Recorded(record.key))),
            None
          )
        )
        val checked = rows(world.carried, Entry.Name("entities/corrections.ndjson"), Bundle.Scope(None))
          .map(row => readFromString[CatalogueLine.Correction](Text.raw(row.payload)))
        val label = checked.find(_.field == Event.Correction.Field.Label.wire).get
        assertEquals(label.status, Event.Correction.Status.Conflict.wire)
        assertEquals(label.value.asString, Some("\"A corrected eruption\""))
        assertEquals(label.upstreamNow.flatMap(_.asString), Some("\"A newly revised eruption\""))
        assertEquals(
          checked.find(_.field == Event.Correction.Field.TimeSpan.wire).map(_.status),
          Some(Event.Correction.Status.Active.wire)
        )
      }
  }
