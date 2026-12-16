package com.histmersion
package server

import config.data.HistoryConfig
import config.settings.Layers
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.events.{EventExchange, PostgresEventExchange}
import domain.catalogue.exchange.CatalogueExchange
import domain.catalogue.periods.{PeriodExchange, PostgresPeriodExchange}
import domain.catalogue.places.{PlaceExchange, PostgresPlaceExchange}
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.sources.SourceService
import domain.media.assets.{IdentityService, IdentityStore}
import domain.research.articles.ArticleService
import util.data.exchange.{Carried, History, PostgresHistoryRepository, PostgresSessionRepository, Session}
import util.data.maintenance.Permit
import util.database.SharedTransactor
import util.http.Http
import util.identity.{Alias, PostgresAliasHistory, PostgresRecordRepository, RecordService}
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

import java.time.Clock

import scala.caps.SharedCapability

final class MergeWiring(val sessions: Session.Service, val history: History, val settings: Live[History.Settings])
    extends SharedCapability

object MergeWiring:
  def nodes(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[History.Settings]] =
    graph
      .node[History.Settings](
        Plan.Name("merge.history.settings"),
        Vector.empty,
        Vector(Plan.Key("histmersion.merge-history"))
      )(building =>
        HistoryConfig
          .read(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.merge-history"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def live(
      transactor: Transactor & SharedTransactor,
      shared: SharedTransactor,
      sources: SourceService,
      articles: ArticleService,
      site: Carried.Site,
      permit: Permit,
      settings: Live[History.Settings],
      clock: Clock
  ): MergeWiring =
    val labels = HistoryNames(
      CatalogueExchange.Database(transactor, shared),
      sources,
      FindingExchange(PostgresFindingExchange()),
      articles,
      PlaceExchange(PostgresPlaceExchange()),
      PeriodExchange(PostgresPeriodExchange()),
      EventExchange(PostgresEventExchange()),
      IdentityService(transactor, IdentityStore(), RecordService(transactor, PostgresRecordRepository())),
      GoalService(transactor, PostgresGoalRepository()),
      QueueService(transactor, PostgresQueueRepository(), site),
      Alias.History(transactor, PostgresAliasHistory()),
      settings
    )
    MergeWiring(
      Session.Service(transactor, PostgresSessionRepository(), clock, permit),
      History(transactor, PostgresHistoryRepository(), labels),
      settings
    )
