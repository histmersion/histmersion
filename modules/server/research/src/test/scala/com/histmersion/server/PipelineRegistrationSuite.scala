package com.histmersion
package server

import config.settings.Layers
import domain.automation.goals.GoalPlanning
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.problem.Problems
import domain.library.workflows.{AcquisitionSweep, CurrencyCheck, EnrichSource}
import domain.research.workflows.{CompileArticle, ProposeArticles, ReviewArticle}
import util.http.Http
import util.runtime.Graph

import munit.FunSuite

final class PipelineRegistrationSuite extends FunSuite:
  private def ownerShaped: String =
    """histmersion {
      acquire.tls.system-trust = true
      acquire.landing.deny-hosts-extra = "example.invalid"
      backups.keep = 2
      ui.base-map-source = "auto"
      agents {
        max-concurrent-runs = 6
        quota {
          chatgpt-plan { max-calls-in-flight = 4 }
          claude-plan { max-calls-in-flight = 4 }
        }
        step { max-tokens = 32000 }
        approvals {
          article-plan = auto
          goal-plan = manual
          article-publish = checked
        }
        autopilot {
          ingest-per-day = 60
          watch-ingest-per-day = 15
          ingest-backlog-share = 0.34
          max-unfinished-goals = 60
        }
        approvals.auto.publish-backlog-share = 0.34
        approvals.auto.publish-per-day = 30
        review { article-chars = 90000 }
      }
      plugins {
        ai-claude-code { enabled = true }
        ai-codex { enabled = true }
        ai-opencode { enabled = false }
      }
    }"""

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  test("a config shaped like the owner's reads every input the seven live pipelines are registered from"):
    given Http = TestResearchDefaults.offline
    val layers = Layers
      .of(TestResearchDefaults.bundled, Layers.UserFile.none, Map.empty)
      .flatMap(_.withUserText(ownerShaped))
      .fold(problem => fail(problem.toString), identity)
    val graph = Graph[Layers, Http^{}](layers, TestResearchDefaults.clock)
    val _ = ok(AgentsComposition.spendingSettings(graph))
    val _ = ok(AgentsComposition.modelDefaults(graph))
    val _ = ok(AgentsComposition.planSettings(graph))
    val _ = ok(AgentsComposition.planProbe(graph))
    val _ = ok(AgentsComposition.stepLimits(graph))
    val _ = ok(RunsComposition.runTokenGrace(graph))
    val _ = ok(LibraryComposition.currencySettings(graph))
    val _ = ok(ResearchComposition.goalPlanningInputs(graph))
    val _ = ok(ResearchComposition.enrichmentInputs(graph))
    val _ = ok(ResearchComposition.acquisitionInputs(graph))
    val _ = ok(ResearchComposition.researchWorkflowInputs(graph))

  test("the seven pipelines live runs name are registered at the versions those runs were stored with"):
    val registered =
      Vector(
        CurrencyCheck.definition,
        GoalPlanning.definition,
        EnrichSource.definition,
        AcquisitionSweep.definition,
        ReviewArticle.definition,
        CompileArticle.definition,
        ProposeArticles.definition
      ).map(definition => definition.id -> definition.version).toMap
    assertEquals(
      registered,
      Map(
        WorkflowDefinition.Id("currency-check") -> WorkflowDefinition.Version(1),
        WorkflowDefinition.Id("plan-goal") -> WorkflowDefinition.Version(1),
        WorkflowDefinition.Id("enrich-source") -> WorkflowDefinition.Version(2),
        WorkflowDefinition.Id("acquisition-sweep") -> WorkflowDefinition.Version(1),
        WorkflowDefinition.Id("review-article") -> WorkflowDefinition.Version(6),
        WorkflowDefinition.Id("compile-article") -> WorkflowDefinition.Version(2),
        WorkflowDefinition.Id("propose-articles") -> WorkflowDefinition.Version(1)
      )
    )
