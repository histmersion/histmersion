package com.histmersion
package server

import config.automation.{
  AgentStateConfig,
  ApprovalConfig,
  CodexRetentionConfig,
  GenerationConfig,
  PromptConfig,
  RunDocumentConfig,
  RunReadConfig,
  RunSupervisorConfig,
  RunTokenConfig,
  RunWatchdogConfig,
  ToolResultCapConfig
}
import config.settings.Layers
import domain.automation.agents.{
  RunDocuments,
  RunRead,
  RunService,
  RunSupervisor,
  RunToken,
  RunWatchdog,
  Scratch,
  ToolResultCap
}
import domain.automation.agents.generation.{AgentGeneration, Canonical}
import domain.automation.approvals.ApprovalService
import domain.automation.models.CodexRetention
import domain.kernel.problem.Problems
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

object RunsComposition:
  def agentStateLimits(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Scratch.Limits]] =
    graph
      .node[Scratch.Limits](Plan.Name("agents.state"), Vector.empty, Vector(Plan.Key("histmersion.agents.state")))(
        building =>
          AgentStateConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.state"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def agentGeneration(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[AgentGeneration]] =
    graph
      .node[AgentGeneration](
        Plan.Name("agents.generation"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.server.public-url"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.runtimes")
        )
      )(building =>
        GenerationConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.runtimes"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def runReading(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[RunRead.Settings]] =
    graph
      .node[RunRead.Settings](
        Plan.Name("agents.run-reading"),
        Vector.empty,
        Vector(Plan.Key("histmersion.limits"), Plan.Key("histmersion.agents.run-facet-values"))
      )(building =>
        RunReadConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-facet-values"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def runSupervision(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[RunSupervisor.Settings]] =
    graph
      .node[RunSupervisor.Settings](
        Plan.Name("agents.supervision"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.enabled"),
          Plan.Key("histmersion.agents.max-concurrent-runs"),
          Plan.Key("histmersion.agents.lease"),
          Plan.Key("histmersion.agents.trace")
        )
      )(building =>
        RunSupervisorConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def runWatchdog(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[RunWatchdog.Settings]] =
    graph
      .node[RunWatchdog.Settings](
        Plan.Name("agents.watchdog"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.watchdog"), Plan.Key("histmersion.agents.providers"))
      )(building =>
        RunWatchdogConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.watchdog"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def runDocuments(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, RunService.Documents] =
    graph
      .node[RunService.DocumentLimits](
        Plan.Name("agents.run-documents"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.run-documents"))
      )(building =>
        RunDocumentConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-documents"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => RunDocuments(Live.of(graph, hot)))

  def runTokenGrace(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[RunToken.Grace]] =
    graph
      .node[RunToken.Grace](
        Plan.Name("agents.run-tokens"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.run-tokens"))
      )(building =>
        RunTokenConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-tokens"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def codexRetention(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CodexRetention]] =
    graph
      .node[CodexRetention](
        Plan.Name("agents.codex-retention"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.providers.codex"), Plan.Key("histmersion.plugin-host.tools.sqlite3"))
      )(building =>
        CodexRetentionConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.providers.codex"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def toolResultCaps(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[ToolResultCap]] =
    graph
      .node[ToolResultCap](Plan.Name("agents.tools"), Vector.empty, Vector(Plan.Key("histmersion.agents.tools")))(
        building =>
          ToolResultCapConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.tools"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def approvalSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[ApprovalService.Settings]] =
    graph
      .node[ApprovalService.Settings](
        Plan.Name("agents.approvals"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.approvals"))
      )(building =>
        ApprovalConfig
          .read(building.config.resolved)
          .map(_.settings)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.approvals"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def promptDirectories(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[Canonical.Directory]] =
    graph
      .node[Canonical.Directory](
        Plan.Name("agents.prompts"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.prompts-dir"))
      )(building =>
        PromptConfig
          .directory(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.prompts-dir"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))
