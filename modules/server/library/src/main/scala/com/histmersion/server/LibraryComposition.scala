package com.histmersion
package server

import config.library.{
  AcquirePolicyConfig,
  AcquisitionConfig,
  AutoEnrichConfig,
  CandidateLimitsConfig,
  CandidateSweepConfig,
  CurrencyConfig,
  OpenWorkConfig,
  RecheckConfig,
  SeedingConfig
}
import config.plugins.FetchChainConfig
import domain.automation.subjects.Approval
import config.settings.Layers
import domain.kernel.problem.Problems
import domain.library.acquisition.{Acquiring, CandidateService, ChainFetching, Recheck, Sweeping, Verdict}
import domain.library.managers.Seeding
import domain.library.workflows.{AutoEnrich, CurrencyCheck}
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

object LibraryComposition:
  def verdictSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Verdict.Settings]] =
    graph
      .node[Verdict.Settings](
        Plan.Name("acquire.verdicts"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.recheck"))
      )(building =>
        AcquisitionConfig
          .settings(building.config.resolved)
          .map(_.verdicts)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.recheck"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def acquirePolicy(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Acquiring.Policy]] =
    graph
      .node[Acquiring.Policy](
        Plan.Name("acquire.policy"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.allow-unauthorised"))
      )(building =>
        AcquirePolicyConfig
          .settings(building.config.resolved)
          .map(_.policy)
          .left
          .map(_ =>
            NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.allow-unauthorised")))
          )
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def fetchSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[ChainFetching.Settings]] =
    graph
      .node[ChainFetching.Settings](
        Plan.Name("acquire.chain"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.chain"), Plan.Key("histmersion.acquire.allow-unauthorised"))
      )(building =>
        FetchChainConfig
          .settings(building.config.resolved)
          .map(read => ChainFetching.Settings(read.order, read.unauthorised))
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.chain"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def candidateLimits(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[CandidateService.Limits]] =
    graph
      .node[CandidateService.Limits](
        Plan.Name("acquire.candidate-limits"),
        Vector.empty,
        Vector(Plan.Key("histmersion.limits"))
      )(building =>
        CandidateLimitsConfig
          .settings(building.config.resolved)
          .map(_.limits)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.limits"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def recheckSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Recheck.Settings]] =
    graph
      .node[Recheck.Settings](
        Plan.Name("acquire.recheck"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.recheck"))
      )(building =>
        RecheckConfig
          .read(building.config.resolved)
          .map(_.settings)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.recheck"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def autoEnrichSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[AutoEnrich.Settings]] =
    graph
      .node[AutoEnrich.Settings](
        Plan.Name("agents.auto-enrich"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.enabled"), Plan.Key("histmersion.agents.auto-enrich"))
      )(building =>
        AutoEnrichConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.auto-enrich"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def currencySettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[CurrencyCheck.Settings]] =
    graph
      .node[CurrencyCheck.Settings](
        Plan.Name("agents.currency"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.scheduler.currency-sources"),
          Plan.Key("histmersion.agents.scheduler.followups-per-source")
        )
      )(building =>
        CurrencyConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.scheduler"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def seedSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Seeding.Settings]] =
    graph
      .node[Seeding.Settings](
        Plan.Name("agents.seeding"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.scheduler.seed-goals-per-tick"),
          Plan.Key("histmersion.agents.scheduler.seed-every-hours"),
          Plan.Key("histmersion.agents.scheduler.seed-ingest-per-goal")
        )
      )(building =>
        SeedingConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.scheduler"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def recheckSchedule(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Recheck.Schedule]] =
    graph
      .node[Recheck.Schedule](
        Plan.Name("acquire.schedule"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.recheck"), Plan.Key("histmersion.agents"))
      )(building =>
        RecheckConfig
          .schedule(building.config.resolved)
          .left
          .map(_ =>
            NonEmptyVector.one(
              Setting.Problem.Malformed(Setting.Key("histmersion.acquire.recheck"))
            )
          )
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def sweepSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Sweeping.Settings]] =
    graph
      .node[Sweeping.Settings](
        Plan.Name("acquire.candidates"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.candidates"))
      )(building =>
        CandidateSweepConfig
          .read(building.config.resolved)
          .map(_.settings)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.candidates"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def decisionModes(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Set[Approval.Kind]]] =
    graph
      .node[Set[Approval.Kind]](
        Plan.Name("research.decisions"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.approvals"))
      )(building =>
        OpenWorkConfig
          .read(building.config.resolved)
          .map(_.automatic)
          .left
          .map(_ =>
            NonEmptyVector.one(
              Setting.Problem.Malformed(Setting.Key("histmersion.agents.approvals"))
            )
          )
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))
