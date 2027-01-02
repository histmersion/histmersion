package com.histmersion
package domain.automation.scheduler

import api.automation.scheduler.SchedulerOperations
import domain.automation.agents.RunControllers
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}
import util.nonempty.NonEmptyVector

final class SchedulerHandlers(controllers: Option[SchedulerControllers], authorizer: Authorizer)
    extends Handlers[SchedulerOperations]:
  def answer[I, O](operation: SchedulerOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: SchedulerOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    def available: Either[Problems, SchedulerControllers] =
      controllers.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))
    def read[A](work: SchedulerControllers => Either[Problems, A]): Either[Problems, A] =
      authorizer.lend(Grant.ResearchRead, principal)(available.flatMap(work)).flatten
    def write[A](work: SchedulerControllers => Either[Problems, A]): Either[Problems, A] =
      authorizer.lend(Grant.ResearchWrite, principal)(available.flatMap(work)).flatten
    operation match
      case SchedulerOperations.ShowScheduler => read(_.status(input))
      case SchedulerOperations.SetStrategy   => write(_.choose(input))
      case SchedulerOperations.WhyItem       => read(_.why(input))
      case SchedulerOperations.ShowStalls    => read(_.stalls(input))
      case SchedulerOperations.ShowFocus     => read(_.shown)
      case SchedulerOperations.SetFocus      => write(_.focused(input, caller))
      case SchedulerOperations.ShowSchedule  => read(_.schedule)
