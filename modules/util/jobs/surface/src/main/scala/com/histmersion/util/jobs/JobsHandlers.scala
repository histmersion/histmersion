package com.histmersion.util.jobs

import com.histmersion.api.jobs.JobsOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class JobsHandlers(controllers: JobsControllers^, authorizer: Authorizer) extends Handlers[JobsOperations]:
  def answer[I, O](operation: JobsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case JobsOperations.Show  => authorizer.lend(Grant.InstanceRead, principal)(controllers.show(input)).flatten
      case JobsOperations.Pause =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.control(input, Job.Control.Action.Pause)).flatten
      case JobsOperations.Resume =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.control(input, Job.Control.Action.Resume)).flatten
      case JobsOperations.Cancel =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.control(input, Job.Control.Action.Cancel)).flatten
