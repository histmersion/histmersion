package com.histmersion
package domain.automation.workflows

import com.histmersion.domain.automation.goals.ObjectiveProgress
import com.histmersion.domain.automation.managers.ManagerKindDefinition
import com.histmersion.domain.automation.AgentRole
import com.histmersion.domain.automation.Goal
import com.histmersion.domain.research.Slug
import com.histmersion.lint.{tolerated, LintRule}

final class Workflows private (
    val definitions: List[WorkflowDefinition],
    val tools: List[ToolContribution],
    val managerKinds: List[ManagerKindDefinition],
    val objectives: List[ObjectiveProgress]
):
  private val byId: Map[WorkflowId, WorkflowDefinition] = definitions.map(d => d.id -> d).toMap

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(raw: String): Option[WorkflowDefinition] =
    WorkflowId.option(raw.trim.toLowerCase(java.util.Locale.ROOT)).flatMap(byId.get)

  def definition(id: WorkflowId): Option[WorkflowDefinition] = byId.get(id)

  def linked(): Map[Goal.Slug, List[Slug]] =
    objectives.flatMap(_.linked().toList).groupMap(_._1)(_._2).view.mapValues(_.flatten).toMap

  def finished(): Set[Slug] = objectives.flatMap(_.finished()).toSet

  def toolNames: List[ToolName] = tools.map(_.name)

  def replaced(definition: WorkflowDefinition): Workflows =
    val rest = definitions.filterNot(_.id == definition.id)
    new Workflows(
      if rest.size == definitions.size then definitions :+ definition
      else definitions.map(d => if d.id == definition.id then definition else d),
      tools,
      managerKinds,
      objectives
    )

object Workflows:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(contributions: Contributions): Either[String, Workflows] =
    val Contributions(definitions, tools, kinds, objectives) = contributions
    val twice = definitions.groupBy(_.id.value).collect { case (id, ds) if ds.size > 1 => id }.toList.sorted
    val twiceTools = tools.groupBy(_.name.value).collect { case (n, ts) if ts.size > 1 => n }.toList.sorted
    val known = tools.map(_.name).toSet
    val unknown = definitions.flatMap { d =>
      val missing = AgentRole.values.toList.flatMap(r => d.allowedTools(r).filterNot(known)).map(_.value).distinct
      Option.when(missing.nonEmpty)(s"${d.id.value} names tools nobody contributes: ${missing.sorted.mkString(", ")}")
    }
    val twiceKinds = kinds.groupBy(_.kind.wire.value).collect { case (k, ks) if ks.size > 1 => k }.toList.sorted
    val twiceItems =
      kinds.flatMap(_.items).groupBy(_.value).collect { case (i, is) if is.size > 1 => i }.toList.sorted
    if twice.nonEmpty then Left(s"workflows registered twice: ${twice.mkString(", ")}")
    else if twiceTools.nonEmpty then Left(s"agent tools registered twice: ${twiceTools.mkString(", ")}")
    else if unknown.nonEmpty then Left(unknown.mkString("; "))
    else if twiceKinds.nonEmpty then Left(s"manager kinds registered twice: ${twiceKinds.mkString(", ")}")
    else if twiceItems.nonEmpty then Left(s"item kinds two manager kinds drive: ${twiceItems.mkString(", ")}")
    else Right(new Workflows(definitions, tools, kinds, objectives))
