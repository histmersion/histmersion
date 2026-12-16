package com.histmersion
package server

import config.data.{HistoryConfig, MergeConfig}
import config.settings.Layers
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.subjects.Subject
import domain.automation.worklists.{MergeFollowUps as OwnerFollowUps, PostgresQueueRepository, QueueService}
import domain.catalogue.events.{EventExchange, PostgresEventExchange}
import domain.catalogue.exchange.CatalogueExchange
import domain.catalogue.periods.{PeriodExchange, PostgresPeriodExchange}
import domain.catalogue.places.{PlaceExchange, PostgresPlaceExchange}
import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.findings.exchange.{FindingExchange, PostgresFindingExchange}
import domain.library.sources.SourceService
import domain.media.assets.{IdentityService, IdentityStore}
import domain.research.articles.ArticleService
import kernel.Newtype
import util.data.backup.Backup
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Carried,
  History,
  Kind,
  MergeApply,
  MergePlanner,
  PlanQuestions,
  PostgresHistoryRepository,
  PostgresSessionRepository,
  Report,
  Session
}
import util.data.maintenance.Permit
import util.database.SharedTransactor
import util.http.Http
import util.identity.{Alias, IdentityExchange, PostgresAliasHistory, PostgresRecordRepository, Record, RecordService}
import util.jobs.{JobService, MergeApplyRuns, PostgresJobRepository}
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration}

import scala.caps.SharedCapability

final class MergeWiring(
    val sessions: Session.Service,
    val history: History,
    val settings: Live[History.Settings],
    val runs: MergeApplyRuns,
    val waitForRequest: Live[Duration]
) extends SharedCapability

object MergeWiring:
  final class FollowUps(owner: OwnerFollowUps, identity: IdentityExchange, site: Carried.Site)
      extends MergeApply.FollowUps:
    def record(plan: MergePlanner.Result, merge: Id[History.Merge], backup: Backup.File, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, MergeApply.Followed] =
      given Creator = creator
      for
        _ <- plan.merge.folds.foldLeft[Either[Problems, Unit]](Right(())) { (done, fold) =>
          for
            _ <- done
            kind <- plan.rows
              .find(_.line.foreign == fold.from)
              .map(_.line.kind)
              .toRight(NonEmptyVector.one(History.Refused.InvalidState))
            _ <- identity.redirect(
              Alias(
                retired = fold.from,
                current = fold.to,
                kind.record,
                Some(Id.lift[Alias.Merge].carried(merge)),
                Record.Time.lift.carried(Bundle.Time.now(site.clock))
              )
            )
          yield ()
        }
        recorded <- owner.record(
          OwnerFollowUps.Input(
            Text.from(plan),
            plan.manifest.bundleId,
            Id.lift[OwnerFollowUps.Merge].carried(merge),
            sourcesMerged = Count.merged(plan),
            sourcesNew = Count.inserted(plan),
            plan.merge.effects.reviews.map(Subject.lift.carried(_)),
            backup
          )
        )
        log <- Report.LogEntry.lift.parsed(recorded.log).left.map(_ => NonEmptyVector.one(History.Refused.InvalidState))
      yield MergeApply.Followed(
        recorded.reviews.map(PlanQuestions.Text.lift.carried(_)),
        log
      )

    private object Count extends Newtype[Int, Pure]:
      def merged(plan: MergePlanner.Result): OwnerFollowUps.Count = OwnerFollowUps.Count.lift.carried(
        carry(
          plan.rows.count(row => row.line.kind == Kind.Source && plan.merge.folds.exists(_.from == row.line.foreign))
        )
      )
      def inserted(plan: MergePlanner.Result): OwnerFollowUps.Count = OwnerFollowUps.Count.lift.carried(
        carry(
          plan.rows.count(row => row.line.kind == Kind.Source && row.decision == BundlePlan.Decision.Insert)
        )
      )

    private object Text extends Newtype[String, Pure]:
      def from(plan: MergePlanner.Result): OwnerFollowUps.Label = OwnerFollowUps.Label.lift.carried(
        plan.manifest.instance.label.fold(carry(plan.manifest.instance.id.toString))(lift.carried(_))
      )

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

  def waitNodes(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Duration]] =
    graph
      .node[Duration](
        Plan.Name("merge.apply.wait"),
        Vector.empty,
        Vector(Plan.Key("histmersion.merge.apply-wait-seconds"))
      )(building =>
        MergeConfig
          .waitForRequest(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.merge.apply-wait-seconds"))))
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
      waitForRequest: Live[Duration],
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
      settings,
      MergeApplyRuns(JobService(transactor, PostgresJobRepository(), clock, site.ids), shared),
      waitForRequest
    )
