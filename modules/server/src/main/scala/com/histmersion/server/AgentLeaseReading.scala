package com.histmersion
package server

import api.data.diagnostics.AboutView
import domain.automation.agents.{Lease, LeaseService}
import domain.kernel.problem.Problems
import server.views.AboutControllers

import java.time.Clock

final class AgentLeaseReading(leases: Option[LeaseService], owners: RunOwners, clock: Clock)
    extends AboutControllers.AgentLease:
  def held: Either[Problems, Option[AboutView.About.AgentLease]] =
    leases.fold[Either[Problems, Option[AboutView.About.AgentLease]]](Right(None))(
      _.holder(Lease.Name.agents).map(_.map { found =>
        val until = AboutView.About.AgentLease.Until.lift.rewrapped(found.until)
        val owner = AboutView.About.AgentLease.Owner.lift.rewrapped(found.owner)
        AboutView.About.AgentLease(
          owner = owner,
          until = until,
          expired =
            AboutView.About.AgentLease.Until.passed(until = until, now = AboutView.About.AgentLease.Until.now(clock)),
          thisServer = AboutView.About.AgentLease.thisServer(owner, Option.when(owners.mine(found.owner))(owner))
        )
      })
    )
