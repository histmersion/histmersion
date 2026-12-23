package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunState
import domain.kernel.entity.Id
import domain.library.findings.Finding
import domain.library.sources.Source
import util.jobs.RunJobs

enum AutoEnrich derives CanEqual:
  case Ready, Off
  case Enriched(why: AutoEnrich.Rationale)

object AutoEnrich:
  enum Switch derives CanEqual:
    case On, Off

  final case class Settings(agents: Switch, autoEnrich: Switch) derives CanEqual
  final case class PriorRun(id: Id[RunJobs.Row], state: RunState, dry: RunJobs.Dry) derives CanEqual
  final case class Facts(findings: Finding.Count, notes: Option[Source.Notes], runs: Vector[PriorRun])

  enum Rationale derives CanEqual:
    case Findings(count: Finding.Count)
    case Notes
    case RunLive(run: PriorRun)

  def enrichedBy(facts: Facts): Option[Rationale] =
    decide(Settings(agents = Switch.On, autoEnrich = Switch.On), facts) match
      case Enriched(why) => Some(why)
      case Ready | Off   => None

  def decide(settings: Settings, facts: Facts): AutoEnrich =
    if settings.agents == Switch.Off || settings.autoEnrich == Switch.Off then Off
    else if facts.findings != Finding.Count(0) then Enriched(Rationale.Findings(facts.findings))
    else if facts.notes.flatMap(_.trimmed).nonEmpty then Enriched(Rationale.Notes)
    else
      facts.runs
        .find(run => run.dry == RunJobs.Dry.No && run.state != RunState.Failed && run.state != RunState.Cancelled)
        .fold[AutoEnrich](Ready)(run => Enriched(Rationale.RunLive(run)))
