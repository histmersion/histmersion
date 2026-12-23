package com.histmersion
package domain.library.managers

import domain.automation.agents.RunOptions
import domain.automation.workflows.ManagerKindDefinition
import domain.automation.workflows.ManagerKindDefinition.{JobType, SettingKey}
import domain.kernel.creator.Creator
import util.runtime.Live

final class LibraryKinds(
    sources: EnrichKind.Sources,
    goals: WatchKind.Goals,
    ingests: WatchKind.Ingests,
    options: RunOptions.Writer
):
  def kinds(watch: Option[Live[WatchKind.Settings]]): Vector[ManagerKindDefinition] =
    Vector(EnrichKind(sources, options)) ++ watch.map(WatchKind(goals, ingests, _, options)).toVector

object LibraryKinds:
  def creator(workflow: Creator.Workflow): Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("library")),
    Creator.Part.Known(workflow),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )

  def enrich: JobType =
    JobType(JobType.Wire("enrich"), JobType.Label("source enrichment"), JobType.Priority(3), JobType.Weight(3))
  def sweep: JobType = JobType(
    JobType.Wire("sweep"),
    JobType.Label("candidate sweeps and their ranking"),
    JobType.Priority(2),
    JobType.Weight(2)
  )
  def currency: JobType =
    JobType(JobType.Wire("currency"), JobType.Label("currency checks"), JobType.Priority(1), JobType.Weight(1))

  def common: Vector[SettingKey] = Vector(
    SettingKey("maxRuns"),
    SettingKey("maxOpen"),
    SettingKey("maxFailures"),
    SettingKey("budgetUsd"),
    SettingKey("models"),
    SettingKey("dailyUsd")
  )

  def watching: Vector[SettingKey] =
    common ++ Vector(SettingKey("sweeps"), SettingKey("autoIngest"), SettingKey("autoIngestPerDay"))
