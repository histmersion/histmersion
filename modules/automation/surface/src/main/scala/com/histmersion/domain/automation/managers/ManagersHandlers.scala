package com.histmersion
package domain.automation.managers

import api.automation.managers.ManagerOperations
import domain.automation.agents.RunControllers
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}
import util.nonempty.NonEmptyVector

final class ManagersHandlers(controllers: Option[ManagerControllers], authorizer: Authorizer)
    extends Handlers[ManagerOperations]:
  def answer[I, O](operation: ManagerOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: ManagerOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    def available: Either[Problems, ManagerControllers] =
      controllers.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))
    def read[A](work: ManagerControllers => Either[Problems, A]): Either[Problems, A] =
      authorizer.lend(Grant.ResearchRead, principal)(available.flatMap(work)).flatten
    def write[A](work: ManagerControllers => Either[Problems, A]): Either[Problems, A] =
      authorizer.lend(Grant.ResearchWrite, principal)(available.flatMap(work)).flatten
    operation match
      case ManagerOperations.ListManagers   => read(_.list)
      case ManagerOperations.ShowManager    => read(_.show(input))
      case ManagerOperations.CreateManager  => write(_.create(input, caller))
      case ManagerOperations.UpdateManager  => write(_.update(input._1, input._2))
      case ManagerOperations.DeleteManager  => write(_.delete(input, caller))
      case ManagerOperations.PauseManager   => write(_.act(input._1, Steering.Action.Pause, input._2, caller))
      case ManagerOperations.ResumeManager  => write(_.act(input, Steering.Action.Resume, None, caller))
      case ManagerOperations.StopManager    => write(_.act(input, Steering.Action.Stop, None, caller))
      case ManagerOperations.ListItems      => read(_.items(input._1, input._2, offset = input._3, limit = input._4))
      case ManagerOperations.AddItems       => write(_.add(input._1, input._2))
      case ManagerOperations.PatchItem      => write(_.patch(input._1, input._2, input._3, caller))
      case ManagerOperations.ListHints      => read(_.hints(input._1, input._2))
      case ManagerOperations.AddHint        => write(_.hint(input._1, input._2, caller))
      case ManagerOperations.RetireHint     => write(_.retire(input._1, input._2))
      case ManagerOperations.ListEvents     => read(_.events(input._1, input._2, input._3))
      case ManagerOperations.Enqueue        => write(_.enqueue(input))
      case ManagerOperations.ListSchedules  => read(_.schedules(input))
      case ManagerOperations.SetSchedule    => write(_.schedule(input._1, input._2, input._3, caller))
      case ManagerOperations.RemoveSchedule => write(_.unschedule(input._1, input._2))
      case ManagerOperations.CreateArea     => write(_.area(input, caller))
