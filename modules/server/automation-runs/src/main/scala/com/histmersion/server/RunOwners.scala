package com.histmersion
package server

import domain.automation.agents.{Lease, RunSupervisor}
import domain.kernel.entity.{Id, IdSource}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.database.SharedState

import io.github.iltotore.iron.constraint.any.Pure

final class RunOwners(ids: IdSource) extends RunSupervisor.Owners:
  private val issued: SharedState[Vector[Lease.Owner]] = SharedState(Vector.empty)

  def fresh: Lease.Owner =
    val owner = RunOwners.Text.of(ids.next[Lease]())
    val _ = issued.updateAndGet(_ :+ owner)
    owner

  def mine(owner: Lease.Owner): Boolean = issued.get().contains(owner)

object RunOwners:
  private object Text extends Newtype[String, Pure]:
    def of(id: Id[Lease]): Lease.Owner = Lease.Owner.lift.carried(carry(id.shown))
