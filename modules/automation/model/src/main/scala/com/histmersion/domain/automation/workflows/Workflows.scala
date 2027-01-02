package com.histmersion
package domain.automation.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, AgentRoster, AgentTool, ToolName}
import domain.automation.managers.Manager
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.nonempty.NonEmptyVector

final class Workflows[C^] private (contributions: Contributions[C]):
  def definitions: Vector[WorkflowDefinition] = contributions.workflows
  def tools: Vector[AgentTool.Contribution^{C}] = contributions.tools
  def agents: Vector[AgentDefinition[?]] = contributions.definitions
  def managerKinds: Vector[ManagerKindDefinition] = contributions.managerKinds
  def objectives: Vector[ObjectiveProgress] = contributions.objectives
  def effects: Vector[ApprovalEffect] = contributions.effects
  def housework: Vector[Housework] = contributions.housework
  def flows: Vector[Flow] = contributions.flows
  def sites: Vector[Flow.Sited] = contributions.sites

  def definition(id: WorkflowDefinition.Id): Option[WorkflowDefinition] = definitions.find(_.id == id)
  def agent(name: AgentDefinition.Name): Option[AgentDefinition[?]] = agents.find(_.name == name)
  def roster: AgentRoster = Workflows.roster(contributions)

object Workflows:
  enum Refused extends Problem derives CanEqual:
    case WorkflowsTwice(ids: Vector[WorkflowDefinition.Id])
    case ToolsTwice(names: Vector[ToolName])
    case DefinitionsTwice(names: Vector[AgentDefinition.Name])
    case ToolsMissing(definition: AgentDefinition.Name, tools: Vector[ToolName])
    case DefinitionUnregistered(workflow: WorkflowDefinition.Id, definition: AgentDefinition.Name)
    case DefinitionOutsideRoles(workflow: WorkflowDefinition.Id, definition: AgentDefinition.Name, role: AgentRole)
    case RoleUnused(definition: AgentDefinition.Name, role: AgentRole, roles: Vector[AgentRole])
    case KindsTwice(kinds: Vector[ManagerKindDefinition.Kind])
    case ItemsTwice(items: Vector[ManagerKindDefinition.Item])
    case JobTypesTwice(jobs: Vector[ManagerKindDefinition.JobType.Wire])
    case StateKeysTwice(keys: Vector[Manager.Item.StateKey])
    case SettingKeysTwice(kind: ManagerKindDefinition.Kind, keys: Vector[ManagerKindDefinition.SettingKey])
    case PipelineUnregistered(item: ManagerKindDefinition.Item, workflow: WorkflowDefinition.Id)
    case ObjectivesTwice(objectives: Vector[ObjectiveProgress.Objective])
    case EffectsTwice(subjects: Vector[ApprovalEffect.Subject])
    case HouseworkTwice(names: Vector[Housework.Name])
    case FlowEndUnknown(flow: Flow, end: Flow.End)
    case FlowsTwice(flows: Vector[Flow])
    case SitesTwice(ends: Vector[Flow.End])
    case SiteUnused(end: Flow.End)

    def outcome: Outcome = Outcome.Fault

  def of[C^](contributions: Contributions[C]): Either[Problems, Workflows[C]] =
    NonEmptyVector.from(refusals(contributions)) match
      case Some(problems) => Left(problems)
      case None           => Right(Workflows(contributions))

  private def roster[C^](contributions: Contributions[C]): AgentRoster =
    AgentRoster(
      contributions.tools.map(_.name),
      (contributions.workflows.flatMap(_.roles) :+ AgentRole.Probe).distinct
    )

  private def refusals[C^](contributions: Contributions[C]): Vector[Problem] =
    val workflows = contributions.workflows
    val definitions = contributions.definitions
    val kinds = contributions.managerKinds
    val objectives = contributions.objectives
    val effects = contributions.effects
    val toolNames = contributions.tools.map(_.name)
    val contributed = toolNames.toSet
    val registered = definitions.map(_.name).toSet
    val roles = roster(contributions).roles
    Vector(
      twice(workflows.map(_.id)).map(Refused.WorkflowsTwice(_)),
      twice(toolNames).map(Refused.ToolsTwice(_)),
      twice(definitions.map(_.name)).map(Refused.DefinitionsTwice(_)),
      twice(kinds.map(_.kind)).map(Refused.KindsTwice(_)),
      twice(kinds.flatMap(_.items.map(_.name))).map(Refused.ItemsTwice(_)),
      twice(kinds.flatMap(_.items.map(_.job.wire))).map(Refused.JobTypesTwice(_)),
      twice(kinds.flatMap(_.items.flatMap(_.state).distinct)).map(Refused.StateKeysTwice(_)),
      twice(objectives.map(_.objective)).map(Refused.ObjectivesTwice(_)),
      twice(effects.map(_.subject)).map(Refused.EffectsTwice(_)),
      twice(contributions.housework.map(_.name)).map(Refused.HouseworkTwice(_))
    ).flatten ++
      kinds.flatMap(kind => twice(kind.settingsKeys).map(Refused.SettingKeysTwice(kind.kind, _)).toVector) ++
      kinds.flatMap(_.items).flatMap { item =>
        item.work match
          case ManagerKindDefinition.Work.Pipeline(workflow) if !workflows.exists(_.id == workflow) =>
            Vector(Refused.PipelineUnregistered(item.name, workflow))
          case ManagerKindDefinition.Work.Pipeline(_) | ManagerKindDefinition.Work.Runless => Vector.empty
      } ++
      flowRefusals(contributions) ++
      definitions.flatMap { definition =>
        val missing = definition.tools.filterNot(contributed)
        Option.when(missing.nonEmpty)(Refused.ToolsMissing(definition.name, missing)).toVector ++
          Option
            .when(!roles.contains(definition.role))(Refused.RoleUnused(definition.name, definition.role, roles))
            .toVector
      } ++
      workflows.flatMap { workflow =>
        workflow.definitions.flatMap { definition =>
          Option
            .when(!registered.contains(definition.name))(Refused.DefinitionUnregistered(workflow.id, definition.name))
            .toVector ++
            Option
              .when(!workflow.roles.contains(definition.role))(
                Refused.DefinitionOutsideRoles(workflow.id, definition.name, definition.role)
              )
              .toVector
        }
      }

  private def flowRefusals[C^](contributions: Contributions[C]): Vector[Problem] =
    val items = contributions.managerKinds.flatMap(_.items.map(_.name)).toSet
    def known(end: Flow.End): Boolean = end match
      case Flow.End.Item(item)                                          => items.contains(item)
      case Flow.End.Decision(_) | Flow.End.List(_) | Flow.End.Scheduler => true
    val flows = contributions.flows
    val named = flows.flatMap(flow => Vector(flow.from, flow.to)).toSet ++ items.map(Flow.End.Item(_))
    val sited = contributions.sites.map(_.end)
    flows.flatMap(flow => Vector(flow.from, flow.to).filterNot(known).map(Refused.FlowEndUnknown(flow, _))) ++
      Option.when(flows.distinct.size != flows.size)(Refused.FlowsTwice(repeated(flows))).toVector ++
      Option.when(sited.distinct.size != sited.size)(Refused.SitesTwice(repeated(sited))).toVector ++
      sited.distinct.filterNot(named.contains).map(Refused.SiteUnused(_))

  private def repeated[K](keys: Vector[K])(using CanEqual[K, K]): Vector[K] =
    keys.filter(key => keys.count(_ == key) > 1).distinct

  private def twice[K: Ordering](keys: Vector[K]): Option[Vector[K]] =
    val repeated = keys.groupBy(identity).collect { case (key, all) if all.size > 1 => key }.toVector.sorted
    Option.when(repeated.nonEmpty)(repeated)
