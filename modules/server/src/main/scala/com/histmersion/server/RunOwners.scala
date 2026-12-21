package com.histmersion
package server

import domain.automation.agents.{Lease, RunSupervisor}
import domain.kernel.entity.{Id, IdSource}
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

final class RunOwners(ids: IdSource) extends RunSupervisor.Owners:
  def fresh: Lease.Owner = RunOwners.Text.of(ids.next[Lease]())

object RunOwners:
  private object Text extends Newtype[String, Pure]:
    def of(id: Id[Lease]): Lease.Owner = Lease.Owner.lift.carried(carry(id.shown))
