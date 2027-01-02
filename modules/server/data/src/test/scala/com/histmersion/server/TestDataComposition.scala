package com.histmersion
package server

import config.data.LintConfig
import config.settings.Layers
import domain.library.acquisition.{Fetching, Searching}
import domain.research.articles.{ArticleService, ResearchState}
import operations.registry.Answers
import util.data.storage.StorageReports
import util.database.SharedState
import util.http.Http
import util.plugins.RelinkRecord
import util.runtime.Live
import util.settings.{Access, Roles}

import org.ekrich.config.{Config, ConfigFactory}

object TestDataComposition:
  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      answers: Answers = ResearchAnswers()
  ): DataComposition =
    Boot(reference, trusted, trustedAs, answers = answers).composition

  final case class Boot(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      articles: ArticleService = ArticleService.InMemory(SharedState(ResearchState.empty)),
      dataRoots: Vector[StorageReports.Target] = Vector.empty,
      contributed: AgentsComposition.Contributed = TestAgentsComposition.Contributed.none,
      relinkRecord: RelinkRecord = RelinkRecord.InMemory(None),
      upstreams: Http = TestDataDefaults.offline,
      outbound: Http = TestDataDefaults.offline,
      fetching: Fetching = TestDataDefaults.noCopies,
      candidateSearching: Searching = Searching.Known(Map.empty, Map.empty),
      backupWiring: Option[BackupWiring^] = None,
      maintenanceWiring: Option[MaintenanceWiring^] = None,
      bundleWiring: Option[BundleWiring^] = None,
      answers: Answers = ResearchAnswers()
  ):
    val research
        : TestResearchComposition.Boot^{contributed, relinkRecord, upstreams, outbound, fetching, candidateSearching} =
      TestResearchComposition.Boot(
        reference,
        trusted,
        trustedAs,
        articles = articles,
        dataRoots = dataRoots,
        storageRegistry = Some(DataComposition.dataRegistry),
        contributed = contributed,
        relinkRecord = relinkRecord,
        upstreams = upstreams,
        outbound = outbound,
        fetching = fetching,
        candidateSearching = candidateSearching,
        answers = answers
      )

    def composition: DataComposition^ = over(research.composition)

    def over(below: ResearchComposition^): DataComposition^ =
      val layers: Config = Layers
        .of(research.reference, Layers.UserFile.none, Map.empty)
        .fold(problem => throw AssertionError(problem.toString), identity)
        .resolved
        .withFallback(ConfigFactory.parseString(TestDataDefaults.bundled))
        .resolve()
      val backups: BackupWiring^ = backupWiring match
        case Some(found) => found
        case None        => TestDataDefaults.backups
      val maintenance: MaintenanceWiring^ = maintenanceWiring match
        case Some(found) => found
        case None        => TestDataDefaults.maintenance(below.sources, backups)
      val bundles: BundleWiring^ = bundleWiring match
        case Some(found) => found
        case None        => TestDataDefaults.bundles(layers, backups)
      DataComposition(
        researching = below,
        clock = research.compositionClock,
        mediaTransactions = research.transactions,
        backups = backups,
        bundles = bundles,
        lintLimit = Live.fixed(
          LintConfig.read(layers).fold(problem => throw AssertionError(problem.toString), identity)
        ),
        maintenance = maintenance,
        merges = TestDataDefaults.merges(layers, backups)
      )
