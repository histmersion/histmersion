package com.histmersion
package server

import config.data.{BundlesConfig, MergeConfig}
import config.settings.Layers
import domain.automation.data.{AutomationExchange, AutomationReferences}
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueItem, QueueService}
import domain.catalogue.events.{Event, EventExchange, PostgresEventExchange}
import domain.catalogue.evidence.{Attestation, AttestationExchange, PostgresAttestationExchange}
import domain.catalogue.exchange.{CatalogueExchange, CatalogueReferences, PostgresCatalogueAuxiliary}
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.periods.{PeriodExchange, PostgresPeriodExchange}
import domain.catalogue.places.{PlaceExchange, PostgresPlaceExchange}
import domain.kernel.database.Transactor
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.acquisition.AssessmentService
import domain.library.citations.exchange.{CitationExchange, PostgresCitationExchange}
import domain.library.exchange.LibraryExchange
import domain.library.findings.Finding
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.sources.{Body, SourceService}
import domain.library.sources.exchange.{PostgresSourceExchange, SourceExchange}
import domain.media.{MediaExchange, PostgresMediaExchange}
import domain.media.assets.{Asset, Bytes}
import domain.media.data.MediaCarried
import domain.media.links.{AssetLink, MediaReferences}
import domain.personal.{PersonalExchange, PostgresPersonalExchange}
import domain.personal.data.PersonalCarried
import domain.research.articles.{ArticleExchange, ArticleService, PostgresArticleExchange, Slug}
import domain.research.data.ResearchExchange
import server.data.IdentityContribution
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundleService,
  Carried,
  ContributedBundles,
  Entry,
  ImportedBundles,
  LiveBundles,
  ManifestEncoding,
  MergeApply,
  MergeHistory,
  MergePlanner,
  MergePlans,
  MergeRule,
  MergeSettings,
  StoredApplyJournal,
  StoredPlans
}
import util.data.maintenance.Permit
import util.data.registry.{Contribution, Registry}
import util.database.{Schema, SharedTransactor}
import util.http.Http
import util.identity.Record
import util.identity.{IdentityExchange, OriginService, PostgresIdentityExchange}
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting
import util.storage.Files

import java.time.Clock

import scala.caps.SharedCapability

final class BundleWiring(
    val service: BundleService,
    val origins: OriginService,
    val settings: Live[Bundle.Settings],
    val permit: Permit,
    val planning: BundleWiring.Planning,
    val imports: ImportedBundles,
    val applying: BundleWiring.Applying
) extends SharedCapability

object BundleWiring:
  trait Applying extends SharedCapability:
    def service(backups: MergeApply.Backups): MergeApply^
  final class Planning(val service: MergePlans, val settings: Live[MergeSettings]) extends SharedCapability

  def media(
      transactor: Transactor,
      shared: SharedTransactor,
      sources: SourceService,
      articles: ArticleService,
      settings: Bundle.Settings
  ): MediaCarried =
    val events = EventExchange(PostgresEventExchange())
    val sourceService = sources
    val references = new MediaReferences.Exchange:
      def source(key: Asset.Source): Either[Problems, Option[Id[Record]]] =
        Citekey.lift.parsed(key).toOption match
          case None      => Right(None)
          case Some(key) => sourceService.known(Set(key), Set.empty).map(_.sources.headOption.map(_.uid))

      override def sourceUids(keys: Set[Asset.Source]): Either[Problems, Map[Asset.Source, Id[Record]]] =
        BundleWiring.sourceUids(sourceService, keys)(key => Citekey.lift.parsed(key).toOption)

      def target(target: AssetLink.Target): Either[Problems, Option[Id[Record]]] = target.kind match
        case AssetLink.Kind.Place   => Right(None)
        case AssetLink.Kind.Source  => source(Asset.Source.lift.carried(target.key))
        case AssetLink.Kind.Event   => transactor.read(events.uid(Event.Id.lift.carried(target.key)))
        case AssetLink.Kind.Article =>
          Slug.lift.parsed(target.key).toOption match
            case None       => Right(None)
            case Some(slug) => articles.known(Set(slug), Set.empty).map(_.articles.headOption.map(_.uid))
        case AssetLink.Kind.Finding =>
          val id = Finding.Id.lift.carried(target.key)
          Finding.Id.source(id) match
            case None      => Right(None)
            case Some(key) => sourceService.findings(key).map(_.find(_.id == id).map(_.uid))
    MediaCarried(
      MediaCarried.Database(transactor, shared),
      MediaExchange(PostgresMediaExchange()),
      references,
      settings.page,
      settings.chunk,
      BundleEncoding.withManifests(ManifestEncoding())
    )

  def research(transactor: Transactor, shared: SharedTransactor, chunk: Bundle.Chunk): ResearchExchange =
    ResearchExchange(
      ArticleExchange(transactor, PostgresArticleExchange()),
      shared,
      BundleEncoding.withManifests(ManifestEncoding()),
      chunk
    )

  def personal(transactor: Transactor, shared: SharedTransactor): PersonalCarried =
    PersonalCarried(PersonalCarried.Database(transactor, shared), PersonalExchange(PostgresPersonalExchange()))

  def identity(transactor: Transactor): IdentityContribution = IdentityContribution(
    IdentityExchange(transactor, PostgresIdentityExchange()),
    BundleEncoding.withManifests(ManifestEncoding())
  )

  def automation(
      transactor: Transactor,
      shared: SharedTransactor,
      sources: SourceService,
      articles: ArticleService,
      site: Carried.Site
  ): AutomationExchange =
    val goals = GoalService(transactor, PostgresGoalRepository())
    val queue = QueueService(transactor, PostgresQueueRepository(), site)
    AutomationExchange(
      goals,
      queue,
      automationReferences(sources, articles, queue),
      shared,
      BundleEncoding.withManifests(ManifestEncoding())
    )

  def automationReferences(
      sources: SourceService,
      articles: ArticleService,
      queue: QueueService
  ): AutomationReferences = new AutomationReferences:
    def uids(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, Id[Record]]] = kind match
      case Goal.Link.Kind.Source =>
        BundleWiring.sourceUids(sources, refs)(ref => Citekey.lift.parsed(ref).toOption)
      case Goal.Link.Kind.Article =>
        val slugs = refs.toVector.flatMap(ref => Slug.lift.parsed(ref).toOption.map(ref -> _))
        if slugs.isEmpty then Right(Map.empty)
        else
          articles.known(slugs.map(_._2).toSet, Set.empty).map { known =>
            val bySlug = known.articles.map(article => article.slug -> article.uid).toMap
            slugs.flatMap((ref, slug) => bySlug.get(known.aliases.getOrElse(slug, slug)).map(ref -> _)).toMap
          }
      case Goal.Link.Kind.QueueItem =>
        val ids =
          refs.toVector.flatMap(ref => QueueItem.Id.fromReference(QueueItem.Text.lift.carried(ref)).map(ref -> _))
        if ids.isEmpty then Right(Map.empty)
        else
          queue.snapshot.map { items =>
            val byId = items.map(item => item.id -> item.mark.uid).toMap
            ids.flatMap((ref, id) => byId.get(id).map(ref -> _)).toMap
          }
      case Goal.Link.Kind.Query => Right(Map.empty)

  def catalogue(
      transactor: Transactor,
      shared: SharedTransactor,
      sources: SourceService,
      page: Bundle.PageSize,
      tolerance: GazetteerService.ToleranceKm
  ): CatalogueExchange^ =
    CatalogueExchange(
      CatalogueExchange.Database(transactor, shared),
      PlaceExchange(PostgresPlaceExchange()),
      PeriodExchange(PostgresPeriodExchange()),
      EventExchange(PostgresEventExchange()),
      AttestationExchange(PostgresAttestationExchange()),
      PostgresCatalogueAuxiliary(tolerance),
      catalogueReferences(sources),
      page,
      BundleEncoding.withManifests(ManifestEncoding())
    )

  def sourceUids[K](sources: SourceService, refs: Set[K])(
      citekey: K => Option[Citekey]
  ): Either[Problems, Map[K, Id[Record]]] =
    val keys = refs.toVector.flatMap(ref => citekey(ref).map(ref -> _))
    if keys.isEmpty then Right(Map.empty)
    else
      sources.known(keys.map(_._2).toSet, Set.empty).map { known =>
        val byCitekey = known.sources.map(source => source.citekey -> source.uid).toMap
        keys.flatMap((ref, key) => byCitekey.get(known.renamed.getOrElse(key, key)).map(ref -> _)).toMap
      }

  def catalogueReferences(sourceService: SourceService): CatalogueReferences = new CatalogueReferences:
    def source(citekey: Event.Citekey): Either[Problems, Option[Id[Record]]] =
      Citekey.lift.parsed(citekey).toOption match
        case None      => Right(None)
        case Some(key) => sourceService.known(Set(key), Set.empty).map(_.sources.headOption.map(_.uid))

    override def sourceUids(citekeys: Set[Event.Citekey]): Either[Problems, Map[Event.Citekey, Id[Record]]] =
      BundleWiring.sourceUids(sourceService, citekeys)(key => Citekey.lift.parsed(key).toOption)

    def finding(citekey: Event.Citekey, id: Attestation.TargetId): Either[Problems, Option[Id[Record]]] =
      val _ = citekey
      val findingId = Finding.Id.lift.carried(id)
      Finding.Id.source(findingId) match
        case None      => Right(None)
        case Some(key) => sourceService.findings(key).map(_.find(_.id == findingId).map(_.uid))

  def library(
      transactor: Transactor,
      assessments: AssessmentService,
      originals: Files,
      settings: Bundle.Settings,
      bodyLength: Body.Length
  ): LibraryExchange^ =
    LibraryExchange(
      transactor,
      SourceExchange(PostgresSourceExchange()),
      FindingExchange(PostgresFindingExchange()),
      CitationExchange(PostgresCitationExchange()),
      assessments,
      originals,
      BundleEncoding.withManifests(ManifestEncoding()),
      settings.page,
      settings.chunk,
      bodyLength
    )

  def source[C^](
      registry: Registry,
      bindings: Vector[Carried^{C}],
      origins: OriginService,
      schema: Schema.Version,
      page: Bundle.PageSize
  ): Bundle.Source^ =
    new ContributedBundles[C](
      registry,
      bindings,
      origins,
      schema,
      BundleEncoding.withManifests(ManifestEncoding()),
      page
    )

  def nodes(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Bundle.Settings]] =
    graph
      .node[Bundle.Settings](Plan.Name("bundle.settings"), Vector.empty, Vector(Plan.Key("histmersion.bundles")))(
        building =>
          BundlesConfig
            .read(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.bundles"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def mergeNodes(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[MergeSettings]] =
    graph
      .node[MergeSettings](Plan.Name("merge.settings"), Vector.empty, Vector(Plan.Key("histmersion.merge")))(building =>
        MergeConfig
          .read(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.merge"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def live[C^](
      settings: Live[Bundle.Settings],
      mergeSettings: Live[MergeSettings],
      registry: Registry,
      bindings: Vector[Carried.Planned^{C}],
      origins: OriginService,
      transactor: Transactor,
      shared: SharedTransactor,
      server: Schema.Version,
      permit: Permit,
      clock: Clock,
      sources: SourceService,
      assessments: AssessmentService,
      originals: Files,
      bodyLength: Body.Length,
      assetLimit: Bytes.Limit,
      tolerance: GazetteerService.ToleranceKm,
      site: Carried.Site
  ): BundleWiring^ =
    val carried = source[C](registry, bindings, origins, server, settings.current.page)
    val archives = LiveBundles(settings, carried, server, ManifestEncoding(), clock)
    val foundation = MergeRule.Set.Foundation(
      origins,
      IdentityExchange(transactor, PostgresIdentityExchange()),
      MergeHistory(transactor, StoredPlans()),
      shared
    )
    val snapshots = MergeRule.Set
      .of[C](registry, bindings, foundation)
      .fold(problems => throw IllegalStateException(problems.toString), value => value)
    BundleWiring(
      BundleService(archives, permit),
      origins,
      settings,
      permit,
      Planning(MergePlans(MergePlanner(shared, snapshots), snapshots, archives), mergeSettings),
      ImportWiring.database(
        transactor,
        shared,
        registry,
        snapshots,
        archives,
        sources,
        assessments,
        originals,
        bodyLength,
        assetLimit,
        tolerance,
        settings,
        site,
        permit
      ),
      new Applying:
        def service(backups: MergeApply.Backups): MergeApply^ =
          ImportWiring.applying(
            transactor,
            shared,
            registry,
            snapshots,
            archives,
            sources,
            assessments,
            originals,
            bodyLength,
            assetLimit,
            tolerance,
            settings,
            site,
            permit,
            backups,
            StoredApplyJournal(site),
            MergeWiring.FollowUps(
              MergeFollowUps(QueueService(transactor, PostgresQueueRepository(), site), shared),
              IdentityExchange(transactor, PostgresIdentityExchange()),
              site
            )
          )
    )

  def unbound(registry: Registry): Bundle.Source = new Bundle.Source:
    def entries: Vector[(Contribution.Owner, Entry)] = registry.carried
    private def unavailable[A]: Either[Problems, A] =
      registry.carried.headOption match
        case Some((owner, entry)) => Left(NonEmptyVector.one(Bundle.Refused.MissingBinding(owner, entry.name)))
        case None                 => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
    def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] =
      val _ = scope
      unavailable
    def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
      val _ = (entry, payload, line)
      unavailable
    def page(
        entry: Entry.Name,
        scope: Bundle.Scope,
        after: Option[Bundle.Cursor],
        size: Bundle.PageSize
    ): Either[Problems, Bundle.Page] =
      val _ = (entry, scope, after, size)
      unavailable
    def consistent(scope: Bundle.Scope, metadata: Bundle.Metadata, files: Vector[Bundle.File]): Either[Problems, Unit] =
      val _ = (scope, metadata, files)
      unavailable
    def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
      val _ = (blob, work)
      unavailable
