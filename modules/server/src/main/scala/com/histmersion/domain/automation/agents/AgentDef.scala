package com.histmersion
package domain.automation.agents

import scala.annotation.tailrec
import com.histmersion.api.automation.Agents.Role
import com.histmersion.domain.automation.workflows.ToolName

import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final case class AgentDef(
    name: AgentDef.Name,
    description: AgentDef.Description,
    role: Role,
    skills: List[AgentDef.Skills],
    include: List[AgentDef.Include],
    tools: List[ToolName],
    web: WebAccess,
    writes: Writes,
    maxTurns: AgentDef.MaxTurns,
    answer: Option[AgentDef.Answer],
    runtimes: Set[AgentRuntime],
    interactive: Option[InteractiveSpec],
    body: AgentDef.Body
):
  def runsOn(r: AgentRuntime): Boolean = runtimes.contains(r)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fingerprint: AgentDef.Fingerprint =
    AgentDef.Fingerprint(
      productIterator.zipWithIndex
        .map((v, i) =>
          productElementName(i) match
            case "tools" => tools.map(AgentDef.enumerated).toString
            case "web"   => AgentDef.enumerated(web)
            case _       => String.valueOf(v)
        )
        .mkString(productPrefix + "(", ",", ")")
    )

object AgentDef:
  type Fingerprint = Fingerprint.T
  object Fingerprint extends Newtype[String, Pure]

  export StepAgent.Wire as Name
  type Description = Description.T
  object Description extends Newtype[String, Pure]
  type Skills = Skills.T
  object Skills extends Newtype[String, Pure]
  type Include = Include.T
  object Include extends Newtype[String, Pure]
  type MaxTurns = MaxTurns.T
  object MaxTurns extends Newtype[Int, Pure]
  type Answer = Answer.T
  object Answer extends Newtype[String, Pure]
  type Body = Body.T
  object Body extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def enumerated(t: ToolName): String = t.value.split('_').map(_.capitalize).mkString

  def enumerated(w: WebAccess): String = w match
    case WebAccess.WebSearch => "Search"
    case other               => other.toString
