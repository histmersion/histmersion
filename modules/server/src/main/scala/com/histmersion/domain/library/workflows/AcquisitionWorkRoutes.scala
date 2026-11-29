package com.histmersion
package domain.library.workflows

import com.histmersion.api.library.AcquisitionWorkApi
import com.histmersion.util.data.maintenance.WriteGate
import com.histmersion.domain.Creator
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import com.histmersion.domain.CreatorControllers
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9PrefixRole, "pending G9 (namespaces, not prefixes)")
object AcquisitionWorkRoutes:
  private given Creator.New = Creator.New.Unattributed(Creator.Surface.Rest)

  def apply(work: => AcquisitionWork): List[ServerEndpoint[Any, Identity]] = List(
    AcquisitionWorkApi.repairAcquire.serverLogic[Identity](in =>
      CreatorControllers.rest(in)(Right(work.agents.maintenance.writing(work.oaBacklog.repair(in))))
    ),
    AcquisitionWorkApi.acquireRecheck.serverLogic[Identity](in =>
      work.agents.maintenance.guard(WriteGate.OperationName("acquire/recheck"))(work.acquireRecheck.run(in))
    )
  )
