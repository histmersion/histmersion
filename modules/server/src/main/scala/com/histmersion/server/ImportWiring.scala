package com.histmersion
package server

import domain.automation.data.AutomationImports
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.events.{EventExchange, PostgresEventExchange}
import domain.catalogue.evidence.{AttestationExchange, PostgresAttestationExchange}
import domain.catalogue.exchange.{CatalogueExchange, CatalogueImports, PostgresCatalogueAuxiliary}
import domain.catalogue.gazetteer.{GazetteerService, PostgresGazetteerRepository}
import domain.catalogue.periods.{PeriodExchange, PostgresPeriodExchange}
import domain.catalogue.places.{PlaceExchange, PostgresPlaceExchange}
import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.acquisition.AssessmentService
import domain.library.exchange.LibraryImports
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.sources.{Body, SourceService}
import domain.media.{MediaExchange, PostgresMediaExchange}
import domain.media.assets.{Asset, Bytes}
import domain.media.data.{MediaCarried, MediaImports}
import domain.media.links.{AssetLink, MediaReferences}
import domain.personal.{PersonalExchange, PostgresPersonalExchange}
import domain.personal.data.{PersonalCarried, PersonalImports}
import domain.research.articles.{ArticleExchange, PostgresArticleExchange}
import domain.research.data.ResearchImports
import server.data.IdentityImports
import util.data.exchange.{
  Bundle,
  Carried,
  ImportedBundles,
  MergeApply,
  MergePlanner,
  MergePlans,
  MergeSettings,
  PlanRelabels,
  Report,
  Resolution,
  StoredImportHistory,
  StoredImportModes,
  StoredImports
}
import util.data.maintenance.Permit
import util.data.registry.Registry
import util.database.SharedTransactor
import util.identity.{IdentityExchange, PostgresIdentityExchange, Record}
import util.runtime.Live
import util.storage.Files

object ImportWiring:
  def database(
      transactor: Transactor,
      shared: SharedTransactor,
      registry: Registry,
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      sources: SourceService,
      assessments: AssessmentService,
      originals: Files,
      bodyLength: Body.Length,
      assetLimit: Bytes.Limit,
      tolerance: GazetteerService.ToleranceKm,
      settings: Live[Bundle.Settings],
      site: Carried.Site,
      permit: Permit
  ): ImportedBundles^ = new ImportedBundles:
    def importFile(
        input: Bundle.Input^,
        resolutions: MergePlans.Resolutions,
        merge: MergeSettings,
        preview: Report.Preview,
        creator: Creator
    )(using Granted.SettingsWrite): Either[Problems, ImportedBundles.Result] =
      importService(
        transactor,
        shared,
        registry,
        snapshots,
        reader,
        sources,
        assessments,
        originals,
        bodyLength,
        assetLimit,
        tolerance,
        settings.current,
        site,
        permit
      ).importFile(input, resolutions, merge, preview, creator)

  def applying(
      transactor: Transactor,
      shared: SharedTransactor,
      registry: Registry,
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      sources: SourceService,
      assessments: AssessmentService,
      originals: Files,
      bodyLength: Body.Length,
      assetLimit: Bytes.Limit,
      tolerance: GazetteerService.ToleranceKm,
      settings: Live[Bundle.Settings],
      site: Carried.Site,
      permit: Permit,
      backups: MergeApply.Backups,
      journal: MergeApply.Journal,
      followUps: MergeApply.FollowUps
  ): MergeApply^ = new MergeApply:
    def applyFile(
        input: Bundle.Input^,
        digest: Bundle.Digest,
        expected: MergePlanner.Hash,
        resolutions: Resolution,
        merge: MergeSettings,
        creator: Creator
    )(using Granted.SettingsWrite): Either[Problems, Report] =
      applyService(
        transactor,
        shared,
        registry,
        snapshots,
        reader,
        sources,
        assessments,
        originals,
        bodyLength,
        assetLimit,
        tolerance,
        settings.current,
        site,
        permit,
        backups,
        journal,
        followUps
      )
        .applyFile(input, digest, expected, resolutions, merge, creator)

  private def importService(
      transactor: Transactor,
      shared: SharedTransactor,
      registry: Registry,
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      sources: SourceService,
      assessments: AssessmentService,
      originals: Files,
      bodyLength: Body.Length,
      assetLimit: Bytes.Limit,
      tolerance: GazetteerService.ToleranceKm,
      settings: Bundle.Settings,
      site: Carried.Site,
      permit: Permit
  ): ImportedBundles^ =
    val identity = IdentityExchange(transactor, PostgresIdentityExchange())
    val places = PlaceExchange(PostgresPlaceExchange())
    val periods = PeriodExchange(PostgresPeriodExchange())
    val events = EventExchange(PostgresEventExchange())
    val attestations = AttestationExchange(PostgresAttestationExchange())
    val auxiliary = PostgresCatalogueAuxiliary(tolerance)
    val articles = ArticleExchange(transactor, PostgresArticleExchange())
    val goals = GoalService(transactor, PostgresGoalRepository())
    val queue = QueueService(transactor, PostgresQueueRepository(), site)
    val media = MediaExchange(PostgresMediaExchange())
    val findings = FindingExchange(PostgresFindingExchange())
    val personal = PersonalExchange(PostgresPersonalExchange())
    val derived = new LibraryImports.Derived:
      def rebuilt(sources: Vector[Id[Record]])(using WriteTx): Either[Problems, Unit] =
        PostgresGazetteerRepository().materialiseSources(sources, tolerance)
    val references = new CatalogueImports.References:
      def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], PlanRelabels.Label]] =
        for
          known <- sources.known(Set.empty, uids)
          found <- transactor.read(findings.labels(uids))
        yield known.sources.map(value => value.uid -> PlanRelabels.Label.lift.carried(value.citekey)).toMap ++
          found.map((uid, label) => uid -> PlanRelabels.Label.lift.carried(label))
    val mediaReferences = new MediaReferences.Import:
      def source(uid: Id[Record]): Either[Problems, Option[Asset.Source]] =
        sources
          .known(Set.empty, Set(uid))
          .map(_.sources.headOption.map(value => Asset.Source.lift.carried(value.citekey)))
      def target(kind: AssetLink.Kind, uid: Id[Record]): Either[Problems, Option[AssetLink.Key]] = kind match
        case AssetLink.Kind.Source  => source(uid).map(_.map(AssetLink.Key.lift.carried(_)))
        case AssetLink.Kind.Finding =>
          transactor.read(findings.labels(Set(uid))).map(_.get(uid).map(AssetLink.Key.lift.carried(_)))
        case AssetLink.Kind.Place =>
          transactor.read(places.labels(Set(uid))).map(_.get(uid).map(AssetLink.Key.lift.carried(_)))
        case AssetLink.Kind.Event =>
          transactor.read(events.labels(Set(uid))).map(_.get(uid).map(AssetLink.Key.lift.carried(_)))
        case AssetLink.Kind.Article =>
          articles.snapshot.map(_.articles.find(_.uid == uid).map(value => AssetLink.Key.lift.carried(value.slug)))
    val staging = StoredImports(
      Vector(
        AutomationImports.Preparation(goals, queue, site),
        CatalogueImports
          .Preparation(
            CatalogueExchange.Database(transactor, shared),
            places,
            periods,
            events,
            references,
            site,
            identity
          ),
        LibraryImports.Preparation(sources, originals, bodyLength, site),
        ResearchImports.Preparation(articles, sources, site),
        MediaImports.Preparation(
          MediaCarried.Database(transactor, shared),
          media,
          mediaReferences,
          assetLimit,
          settings.page,
          site
        ),
        PersonalImports.Preparation(PersonalCarried.Database(transactor, shared), personal),
        IdentityImports.Preparation(site)
      ),
      originals,
      settings.chunk,
      registry
    )
    ImportedBundles(
      transactor,
      shared,
      snapshots,
      reader,
      staging,
      Vector(
        AutomationImports.Writer(goals, queue, identity),
        CatalogueImports.Writer(places, periods, events, attestations, auxiliary, identity),
        LibraryImports.Writer(sources, assessments, identity, derived),
        ResearchImports.Writer(articles, sources, identity, site.clock),
        MediaImports.Writer(media, identity),
        PersonalImports.Writer(personal),
        IdentityImports.Writer(identity)
      ),
      StoredImportModes(),
      StoredImportHistory(site),
      permit
    )

  private def applyService(
      transactor: Transactor,
      shared: SharedTransactor,
      registry: Registry,
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      sources: SourceService,
      assessments: AssessmentService,
      originals: Files,
      bodyLength: Body.Length,
      assetLimit: Bytes.Limit,
      tolerance: GazetteerService.ToleranceKm,
      settings: Bundle.Settings,
      site: Carried.Site,
      permit: Permit,
      backups: MergeApply.Backups,
      journal: MergeApply.Journal,
      followUps: MergeApply.FollowUps
  ): MergeApply^ =
    val identity = IdentityExchange(transactor, PostgresIdentityExchange())
    val places = PlaceExchange(PostgresPlaceExchange())
    val periods = PeriodExchange(PostgresPeriodExchange())
    val events = EventExchange(PostgresEventExchange())
    val attestations = AttestationExchange(PostgresAttestationExchange())
    val auxiliary = PostgresCatalogueAuxiliary(tolerance)
    val articles = ArticleExchange(transactor, PostgresArticleExchange())
    val goals = GoalService(transactor, PostgresGoalRepository())
    val queue = QueueService(transactor, PostgresQueueRepository(), site)
    val media = MediaExchange(PostgresMediaExchange())
    val findings = FindingExchange(PostgresFindingExchange())
    val personal = PersonalExchange(PostgresPersonalExchange())
    val derived = new LibraryImports.Derived:
      def rebuilt(sources: Vector[Id[Record]])(using WriteTx): Either[Problems, Unit] =
        PostgresGazetteerRepository().materialiseSources(sources, tolerance)
    val references = new CatalogueImports.References:
      def labels(uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], PlanRelabels.Label]] =
        for
          known <- sources.known(Set.empty, uids)
          found <- transactor.read(findings.labels(uids))
        yield known.sources.map(value => value.uid -> PlanRelabels.Label.lift.carried(value.citekey)).toMap ++
          found.map((uid, label) => uid -> PlanRelabels.Label.lift.carried(label))
    val mediaReferences = new MediaReferences.Import:
      def source(uid: Id[Record]): Either[Problems, Option[Asset.Source]] =
        sources
          .known(Set.empty, Set(uid))
          .map(_.sources.headOption.map(value => Asset.Source.lift.carried(value.citekey)))
      def target(kind: AssetLink.Kind, uid: Id[Record]): Either[Problems, Option[AssetLink.Key]] = kind match
        case AssetLink.Kind.Source  => source(uid).map(_.map(AssetLink.Key.lift.carried(_)))
        case AssetLink.Kind.Finding =>
          transactor.read(findings.labels(Set(uid))).map(_.get(uid).map(AssetLink.Key.lift.carried(_)))
        case AssetLink.Kind.Place =>
          transactor.read(places.labels(Set(uid))).map(_.get(uid).map(AssetLink.Key.lift.carried(_)))
        case AssetLink.Kind.Event =>
          transactor.read(events.labels(Set(uid))).map(_.get(uid).map(AssetLink.Key.lift.carried(_)))
        case AssetLink.Kind.Article =>
          articles.snapshot.map(_.articles.find(_.uid == uid).map(value => AssetLink.Key.lift.carried(value.slug)))
    val staging = StoredImports(
      Vector(
        AutomationImports.Preparation(goals, queue, site),
        CatalogueImports
          .Preparation(
            CatalogueExchange.Database(transactor, shared),
            places,
            periods,
            events,
            references,
            site,
            identity
          ),
        LibraryImports.Preparation(sources, originals, bodyLength, site),
        ResearchImports.Preparation(articles, sources, site),
        MediaImports.Preparation(
          MediaCarried.Database(transactor, shared),
          media,
          mediaReferences,
          assetLimit,
          settings.page,
          site
        ),
        PersonalImports.Preparation(PersonalCarried.Database(transactor, shared), personal),
        IdentityImports.Preparation(site)
      ),
      originals,
      settings.chunk,
      registry
    )
    MergeApply(
      transactor,
      shared,
      snapshots,
      reader,
      staging,
      Vector(
        AutomationImports.Writer(goals, queue, identity),
        CatalogueImports.Writer(places, periods, events, attestations, auxiliary, identity),
        LibraryImports.Writer(sources, assessments, identity, derived),
        ResearchImports.Writer(articles, sources, identity, site.clock),
        MediaImports.Writer(media, identity),
        PersonalImports.Writer(personal),
        IdentityImports.Writer(identity)
      ),
      StoredImportModes(),
      backups,
      journal,
      followUps,
      permit
    )
