package com.histmersion
package server

import domain.automation.agents.RunSelection
import domain.automation.managers.Manager
import domain.automation.models.Billing
import domain.automation.scheduler.{ModelStanding, Pass}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.problem.Problems
import util.runtime.Live

import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class ModelStandingCell extends Live[ModelStanding]:
  private val held = AtomicReference(ModelStanding.none)

  def current: ModelStanding = held.get()

  def refreshed(
      selection: RunSelection,
      managers: Vector[Manager],
      kinds: Vector[ManagerKindDefinition],
      caps: Map[Pass.Pool, Pass.Places]
  ): ModelStanding =
    val found = ModelStandingCell.reading(selection, managers, kinds, caps)
    held.set(found)
    found

object ModelStandingCell:
  trait Refresh extends SharedCapability:
    def refreshed(managers: Vector[Manager], kinds: Vector[ManagerKindDefinition]): ModelStanding

  object Refresh:
    def unchanged: Refresh = new Refresh:
      def refreshed(managers: Vector[Manager], kinds: Vector[ManagerKindDefinition]): ModelStanding =
        ModelStanding.none

  final class Selected(selection: RunSelection, cell: ModelStandingCell, caps: Map[Pass.Pool, Pass.Places])
      extends Refresh:
    def refreshed(managers: Vector[Manager], kinds: Vector[ManagerKindDefinition]): ModelStanding =
      cell.refreshed(selection, managers, kinds, caps)

  def reading(
      selection: RunSelection,
      managers: Vector[Manager],
      kinds: Vector[ManagerKindDefinition],
      caps: Map[Pass.Pool, Pass.Places]
  ): ModelStanding =
    ModelStanding(
      ModelStanding
        .wanted(managers, kinds)
        .toVector
        .map(asked => asked -> read(selection.viewed(asked.role, asked.chain)))
        .toMap,
      caps
    )

  def read(viewed: Either[Problems, RunSelection.Viewed]): ModelStanding.Reading = viewed match
    case Right(RunSelection.Viewed.Picked(Billing.Plan(pool))) =>
      ModelStanding.Reading.Usable(Some(Pass.Pool.lift.rewrapped(pool)))
    case Right(RunSelection.Viewed.Picked(Billing.Metered(_))) => ModelStanding.Reading.Usable(None)
    case Right(RunSelection.Viewed.Starved) | Left(_)          => ModelStanding.Reading.Starved
