package com.histmersion
package domain.automation.managers

import domain.kernel.entity.Id as EntityId
import util.jobs.RunJobs

final case class ManagerState(
    managers: Map[Manager.Id, Manager],
    items: Map[Manager.Item.Id, Manager.Item],
    events: Vector[Manager.Event],
    hints: Map[Manager.Hint.Id, Manager.Hint],
    uses: Set[(Manager.Hint.Id, EntityId[RunJobs.Row])],
    nextItem: Manager.Item.Id,
    nextEvent: Manager.Event.Id,
    nextHint: Manager.Hint.Id
)

object ManagerState:
  def empty: ManagerState = ManagerState(
    managers = Map.empty,
    items = Map.empty,
    events = Vector.empty,
    hints = Map.empty,
    uses = Set.empty,
    nextItem = Manager.Item.Id.first,
    nextEvent = Manager.Event.Id.first,
    nextHint = Manager.Hint.Id.first
  )
