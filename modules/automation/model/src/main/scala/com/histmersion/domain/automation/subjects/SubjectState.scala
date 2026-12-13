package com.histmersion
package domain.automation.subjects

final case class SubjectState(
    items: Vector[Item],
    steps: Vector[AgentRun.Step],
    runs: Vector[AgentRun],
    goals: Vector[Goal],
    links: Vector[Goal.Link],
    approvals: Vector[Approval],
    autopilot: Autopilot.Switch,
    ingested: Vector[Autopilot.Time]
):
  def items(manager: Item.Manager, kind: Item.Kind, targets: Set[Subject]): Vector[Item] =
    items.filter(item => item.manager == manager && item.kind == kind && targets.contains(item.target))

  def steps(runs: Set[AgentRun.Id]): Vector[AgentRun.Step] = steps.filter(step => runs.contains(step.run))

  def runs(wanted: Set[AgentRun.Id]): Vector[AgentRun] = runs.filter(run => wanted.contains(run.id))

  def linked(kind: Goal.Link.Kind, refs: Set[Subject]): Vector[Goal.Linked] =
    val bySlug = goals.map(goal => goal.slug -> goal).toMap
    links
      .filter(link => link.kind == kind && refs.contains(link.ref))
      .flatMap(link => bySlug.get(link.goal).map(goal => Goal.Linked(link.ref, goal)))

  def waiting(kinds: Set[Approval.Kind], subjects: Set[Subject]): Vector[Approval] =
    approvals.filter(approval => kinds.contains(approval.kind) && subjects.contains(approval.subject))

object SubjectState:
  def empty: SubjectState =
    SubjectState(
      items = Vector.empty,
      steps = Vector.empty,
      runs = Vector.empty,
      goals = Vector.empty,
      links = Vector.empty,
      approvals = Vector.empty,
      autopilot = Autopilot.Switch.off,
      ingested = Vector.empty
    )
