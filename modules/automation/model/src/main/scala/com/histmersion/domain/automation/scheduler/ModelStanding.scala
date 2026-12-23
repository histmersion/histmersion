package com.histmersion
package domain.automation.scheduler

import domain.automation.agents.AgentRole
import domain.automation.managers.{Manager, Supervisor}
import domain.automation.models.Chain
import domain.automation.workflows.ManagerKindDefinition
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final case class ModelStanding(
    readings: Map[ModelStanding.Asked, ModelStanding.Reading],
    caps: Map[Pass.Pool, Pass.Places]
) derives CanEqual

object ModelStanding:
  final case class Asked(role: AgentRole, chain: Option[Chain]) derives CanEqual

  enum Reading derives CanEqual:
    case Usable(pool: Option[Pass.Pool])
    case Starved

  def none: ModelStanding = ModelStanding(Map.empty, Map.empty)

  def asked(manager: Manager, kind: ManagerKindDefinition.ItemKind): Vector[Asked] =
    if kind.model == ManagerKindDefinition.ItemKind.Model.NoModel then Vector.empty
    else
      kind.roles.distinct.map(role =>
        Asked(role, Supervisor.overrides(manager.config, Vector(role)).headOption.map(_.model))
      )

  def wanted(managers: Vector[Manager], kinds: Vector[ManagerKindDefinition]): Set[Asked] =
    val itemKinds = runful(kinds)
    managers
      .filter(manager => manager.state == Manager.State.Active)
      .flatMap(manager =>
        kinds
          .filter(_.kind == manager.kind)
          .flatMap(_.items.map(_.name))
          .flatMap(itemKinds.get)
          .flatMap(asked(manager, _))
      )
      .toSet

  def applied(
      standing: Snapshot.Standing,
      managers: Vector[Manager],
      items: Vector[Manager.Item],
      kinds: Vector[ManagerKindDefinition],
      model: ModelStanding
  ): Snapshot.Standing =
    val itemKinds = runful(kinds)
    val works = managers.flatMap(manager =>
      kinds
        .filter(_.kind == manager.kind)
        .flatMap(_.items.map(_.name))
        .flatMap(itemKinds.get)
        .map(kind => Snapshot.Work(manager.id, kind.name) -> asked(manager, kind).map(read(model, _)))
    )
    val starved = works.collect { case (work, readings) if readings.contains(Reading.Starved) => work }.toSet
    val pools = works.flatMap((work, readings) => pooled(readings).map(work -> _)).toMap
    val busy = items
      .filter(_.status == Manager.Item.Status.Active)
      .flatMap(item => pools.get(Snapshot.Work(item.manager, item.kind)))
      .groupMapReduce(identity)(_ => Places.one)(Places.plus)
    standing
      .modify(_.starved)
      .setTo(standing.starved ++ starved)
      .modify(_.pools)
      .setTo(standing.pools ++ pools)
      .modify(_.poolCaps)
      .setTo(standing.poolCaps ++ model.caps)
      .modify(_.poolBusy)
      .setTo(standing.poolBusy ++ busy)

  private def read(model: ModelStanding, asked: Asked): Reading =
    model.readings.getOrElse(asked, Reading.Usable(None))

  private def pooled(readings: Vector[Reading]): Option[Pass.Pool] =
    val pools = readings.collect { case Reading.Usable(Some(pool)) => pool }
    Option.when(readings.nonEmpty && pools.size == readings.size)(pools.min)

  private def runful(
      kinds: Vector[ManagerKindDefinition]
  ): Map[ManagerKindDefinition.Item, ManagerKindDefinition.ItemKind] =
    kinds
      .flatMap(_.items)
      .filter(_.work != ManagerKindDefinition.Work.Runless)
      .map(kind => kind.name -> kind)
      .toMap

  private object Places extends Newtype[Int, Pure]:
    private[ModelStanding] def one: Pass.Places = Pass.Places.lift.carried(carry(1))
    private[ModelStanding] def plus(one: Pass.Places, other: Pass.Places): Pass.Places =
      Pass.Places.lift.carried(carry(unwrap(lift.carried(one)) + unwrap(lift.carried(other))))
