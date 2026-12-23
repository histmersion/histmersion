package com.histmersion
package domain.automation.workflows

import domain.automation.agents.AgentRole
import domain.automation.managers.{Cron, Manager}
import domain.automation.subjects.Approval
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.SystemRole
import domain.kernel.problem.Problems
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

trait ManagerKindDefinition:
  def kind: ManagerKindDefinition.Kind
  def creator: Creator
  def actsAs: SystemRole
  def items: Vector[ManagerKindDefinition.ItemKind]
  def cron: Option[Cron.Text]
  def defaults: Manager.Config
  def settingsKeys: Vector[ManagerKindDefinition.SettingKey]

  def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target]
  def expand(
      manager: Manager,
      item: ManagerKindDefinition.Item,
      asked: Vector[Manager.Item.Target],
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Expansion]
  def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit]
  def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]]
  def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]]
  def dispatch(
      manager: Manager,
      item: Manager.Item,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Dispatch]
  def evaluate(
      manager: Manager,
      item: Manager.Item,
      settled: ManagerKindDefinition.Settled,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Verdict]
  def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit]
  def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark]

object ManagerKindDefinition:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Item = Item.T
  object Item extends Newtype[String, Pure]

  type SettingKey = SettingKey.T
  object SettingKey extends Newtype[String, Pure]

  type Note = Note.T
  object Note extends Newtype[String, Pure]

  final case class ItemKind(
      name: Item,
      work: Work,
      job: JobType,
      model: ItemKind.Model,
      roles: Vector[AgentRole],
      state: Vector[Manager.Item.StateKey]
  ) derives CanEqual

  object ItemKind:
    enum Model derives CanEqual:
      case Uses, NoModel

  enum Work derives CanEqual:
    case Pipeline(workflow: WorkflowDefinition.Id)
    case Runless

  final case class JobType(wire: JobType.Wire, label: JobType.Label, priority: JobType.Priority, weight: JobType.Weight)
      derives CanEqual

  object JobType:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]
    type Label = Label.T
    object Label extends Newtype[String, Pure]
    type Priority = Priority.T
    object Priority extends Newtype[Int, Pure]
    type Weight = Weight.T
    object Weight extends Newtype[Int, Pure]

  final case class Mark(label: Note, text: Note) derives CanEqual

  final case class Skipped(target: Manager.Item.Target, reason: Note) derives CanEqual

  final case class Expansion(added: Vector[Manager.Item.Added], skipped: Vector[Skipped]) derives CanEqual

  enum Dispatch derives CanEqual:
    case Start(
        workflow: WorkflowDefinition.Id,
        state: Manager.Item.State,
        params: RunJobs.Document,
        budget: Option[RunJobs.BudgetUsd]
    )
    case Settle(status: Manager.Item.Status, outcome: Manager.Item.Outcome)
    case PreCheck(note: Note)
    case Wait(note: Note)

  final case class Settled(run: Id[RunJobs.Row], outcome: Settled.Outcome, error: Option[Note]) derives CanEqual

  object Settled:
    enum Outcome derives CanEqual:
      case Done, Failed, Cancelled

  enum Verdict derives CanEqual:
    case Again(notBefore: Option[Manager.Time], state: Manager.Item.State, note: Note)
    case Finished(outcome: Manager.Item.Outcome, state: Manager.Item.State)
    case Stop(outcome: Manager.Item.Outcome, task: Option[Note], state: Manager.Item.State)
    case Redo(note: Note)
    case Wait(approval: Approval.Id, note: Note)

  enum Decided derives CanEqual:
    case Open, Approved, Rejected, Failed

  trait Site:
    def add(added: Manager.Item.Added): Either[Problems, Manager.Item]
    def chain(into: Manager.Id, added: Manager.Item.Added): Either[Problems, Manager.Item]
    def event(written: Manager.Event.Written): Either[Problems, Manager.Event]
    def approval(id: Approval.Id): Either[Problems, Decided]
    def items(manager: Manager.Id, statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]]
    def standing(manager: Manager.Id): Either[Problems, Vector[Manager.Hint]]
    def now: Manager.Time
