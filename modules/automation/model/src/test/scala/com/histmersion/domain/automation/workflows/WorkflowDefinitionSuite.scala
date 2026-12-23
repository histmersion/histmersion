package com.histmersion
package domain.automation.workflows

import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class WorkflowDefinitionSuite extends FunSuite:
  private def previous: RunJobs.Specification = RunJobs.Specification.empty
    .modify(_.targetKind)
    .setTo(Some(RunJobs.TargetKind("manager")))
    .modify(_.citekey)
    .setTo(Some(RunJobs.Citekey("zqold2000_source")))
    .modify(_.goal)
    .setTo(Some(RunJobs.Goal("linked-goal")))
    .modify(_.model)
    .setTo(Some(RunJobs.Model("local:scripted")))
    .modify(_.budgetTokens)
    .setTo(Some(RunJobs.BudgetTokens(400000L)))
    .modify(_.version)
    .setTo(Some(RunJobs.Version(2)))

  test("a source target supplies its kind and citekey while retaining a linked goal and spending context"):
    val context = WorkflowDefinition.Target.Source.specification(RunJobs.Target("zqnew2001_source"), previous)
    assertEquals(context.targetKind, Some(RunJobs.TargetKind("source")))
    assertEquals(context.citekey, Some(RunJobs.Citekey("zqnew2001_source")))
    assertEquals(context.goal, previous.goal)
    assertEquals(context.model, previous.model)
    assertEquals(context.budgetTokens, previous.budgetTokens)
    assertEquals(context.version, previous.version)

  test("a goal target owns the goal context and clears a stale source citekey"):
    val context = WorkflowDefinition.Target.Goal.specification(RunJobs.Target("actual-goal"), previous)
    assertEquals(context.targetKind, Some(RunJobs.TargetKind("goal")))
    assertEquals(context.goal, Some(RunJobs.Goal("actual-goal")))
    assertEquals(context.citekey, None)

  test("article and manager targets retain their linked goal without retaining a source citekey"):
    Vector(WorkflowDefinition.Target.Article, WorkflowDefinition.Target.Manager).foreach { target =>
      val context = target.specification(RunJobs.Target("target"), previous)
      assertEquals(context.targetKind, Some(RunJobs.TargetKind.lift.carried(target.name)))
      assertEquals(context.goal, previous.goal)
      assertEquals(context.citekey, None)
    }

  test("a source without a goal does not acquire a fabricated goal"):
    val context = WorkflowDefinition.Target.Source.specification(
      RunJobs.Target("zqnew2001_source"),
      RunJobs.Specification.empty
    )
    assertEquals(context.goal, None)
