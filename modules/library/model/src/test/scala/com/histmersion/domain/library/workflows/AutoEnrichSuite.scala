package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunState
import domain.kernel.entity.{Id, IdSource}
import domain.library.findings.Finding
import domain.library.sources.Source
import util.jobs.RunJobs

import munit.FunSuite

import java.time.Instant

final class AutoEnrichSuite extends FunSuite:
  private def run: Id[RunJobs.Row] = IdSource.counting(Instant.parse("2026-12-22T00:00:00Z")).next[RunJobs.Row]()
  private def on: AutoEnrich.Settings =
    AutoEnrich.Settings(agents = AutoEnrich.Switch.On, autoEnrich = AutoEnrich.Switch.On)
  private def empty: AutoEnrich.Facts = AutoEnrich.Facts(Finding.Count(0), None, Vector.empty)

  test("both switches must be on before a source is considered"):
    AutoEnrich.Switch.values.foreach { agents =>
      AutoEnrich.Switch.values.foreach { auto =>
        val settings = AutoEnrich.Settings(agents = agents, autoEnrich = auto)
        assertEquals(
          AutoEnrich.decide(settings, empty),
          if settings == on then AutoEnrich.Ready else AutoEnrich.Off
        )
      }
    }

  test("existing findings and notes outrank every previous run"):
    val prior = AutoEnrich.PriorRun(run, RunState.Running, RunJobs.Dry.No)
    assertEquals(
      AutoEnrich.decide(on, AutoEnrich.Facts(Finding.Count(2), Some(Source.Notes("notes")), Vector(prior))),
      AutoEnrich.Enriched(AutoEnrich.Rationale.Findings(Finding.Count(2)))
    )
    assertEquals(
      AutoEnrich.decide(on, AutoEnrich.Facts(Finding.Count(0), Some(Source.Notes(" notes ")), Vector(prior))),
      AutoEnrich.Enriched(AutoEnrich.Rationale.Notes)
    )
    assertEquals(
      AutoEnrich.decide(on, AutoEnrich.Facts(Finding.Count(0), Some(Source.Notes(" \n\t ")), Vector.empty)),
      AutoEnrich.Ready
    )

  test("dry failed and cancelled runs permit a retry while completed runs prevent duplicates"):
    RunState.values.foreach { state =>
      val dry = AutoEnrich.PriorRun(run, state, RunJobs.Dry.Yes)
      val live = AutoEnrich.PriorRun(run, state, RunJobs.Dry.No)
      assertEquals(AutoEnrich.decide(on, AutoEnrich.Facts(Finding.Count(0), None, Vector(dry))), AutoEnrich.Ready)
      assertEquals(
        AutoEnrich.decide(on, AutoEnrich.Facts(Finding.Count(0), None, Vector(live))),
        if state == RunState.Failed || state == RunState.Cancelled then AutoEnrich.Ready
        else AutoEnrich.Enriched(AutoEnrich.Rationale.RunLive(live))
      )
    }

  test("the first eligible run supplies the reason after ignored dry runs"):
    val ignored = AutoEnrich.PriorRun(run, RunState.Done, RunJobs.Dry.Yes)
    val live = AutoEnrich.PriorRun(run, RunState.Waiting, RunJobs.Dry.No)
    assertEquals(
      AutoEnrich.decide(on, AutoEnrich.Facts(Finding.Count(0), None, Vector(ignored, live))),
      AutoEnrich.Enriched(AutoEnrich.Rationale.RunLive(live))
    )
    assertEquals(AutoEnrich.decide(on, empty), AutoEnrich.Ready)
