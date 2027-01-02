package com.histmersion
package domain.automation.goals

import api.automation.goals.GoalOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}
import util.nonempty.NonEmptyVector

final class GoalHandlers(controllers: GoalControllers, board: Option[GoalBoardControllers], authorizer: Authorizer)
    extends Handlers[GoalOperations]:
  def answer[I, O](operation: GoalOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: GoalOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case GoalOperations.ExportGoals =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.exported).flatten
      case GoalOperations.ListGoals =>
        authorizer
          .lend(Grant.ResearchRead, principal)(controllers.list(input._1, limit = input._2, offset = input._3))
          .flatten
      case GoalOperations.Board =>
        authorizer
          .lend(Grant.ResearchRead, principal)(
            board.toRight(NonEmptyVector.one(GoalBoardControllers.Refused.Unavailable)).flatMap(_.board)
          )
          .flatten
      case GoalOperations.GetGoal =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.get(input)).flatten
      case GoalOperations.ViewGoal =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.view(input)).flatten
      case GoalOperations.PutGoal =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.put(input._1, input._2, caller)).flatten
      case GoalOperations.PatchGoal =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.patch(input._1, input._2, caller)).flatten
      case GoalOperations.DeleteGoal =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.delete(input, caller)).flatten
      case GoalOperations.RenameGoal =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.rename(input._1, input._2, caller)).flatten
      case GoalOperations.LinkGoal =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.link(input._1, input._2, caller)).flatten
      case GoalOperations.UnlinkGoal =>
        authorizer
          .lend(Grant.ResearchWrite, principal)(controllers.unlink(input._1, input._2, input._3, caller))
          .flatten
