package com.histmersion
package domain.automation.workflows

import domain.automation.managers.{Cron, Manager}
import domain.kernel.creator.Creator
import domain.kernel.principal.SystemRole
import domain.kernel.problem.Problems

final class ScriptedKind(
    val kind: ManagerKindDefinition.Kind,
    val items: Vector[ManagerKindDefinition.ItemKind],
    val settingsKeys: Vector[ManagerKindDefinition.SettingKey]
) extends ManagerKindDefinition:
  def creator: Creator = Creator.unrecorded
  def actsAs: SystemRole = SystemRole.Managers
  def cron: Option[Cron.Text] = None
  def defaults: Manager.Config = Manager.Config.empty
  def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target] =
    Right(asked)
  def expand(
      manager: Manager,
      item: ManagerKindDefinition.Item,
      asked: Vector[Manager.Item.Target],
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Expansion] =
    Right(ManagerKindDefinition.Expansion(Vector.empty, Vector.empty))
  def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] = Right(())
  def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    Right(Vector.empty)
  def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    Right(Vector.empty)
  def dispatch(
      manager: Manager,
      item: Manager.Item,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Dispatch] =
    Right(ManagerKindDefinition.Dispatch.Wait(ManagerKindDefinition.Note("scripted")))
  def evaluate(
      manager: Manager,
      item: Manager.Item,
      settled: ManagerKindDefinition.Settled,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Verdict] =
    Right(ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("done"), item.state))
  def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
    Right(())
  def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] = Vector.empty

object ScriptedKind:
  def runless(
      name: ManagerKindDefinition.Item,
      job: ManagerKindDefinition.JobType.Wire
  ): ManagerKindDefinition.ItemKind =
    ManagerKindDefinition.ItemKind(
      name,
      ManagerKindDefinition.Work.Runless,
      ManagerKindDefinition.JobType(
        job,
        ManagerKindDefinition.JobType.Label("scripted"),
        ManagerKindDefinition.JobType.Priority(0),
        ManagerKindDefinition.JobType.Weight(1)
      ),
      ManagerKindDefinition.ItemKind.Model.NoModel,
      Vector.empty,
      Vector.empty
    )
