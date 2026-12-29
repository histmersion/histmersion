package com.histmersion
package domain.automation.agents

import api.automation.agents.{RunInfo, RunOperations}
import api.kernel.creator.Creation
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}
import util.nonempty.NonEmptyVector

final class RunHandlers[C^](controllers: Option[RunControllers^{C}], authorizer: Authorizer)
    extends Handlers[RunOperations]:
  def answer[I, O](operation: RunOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: RunOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    def available: Either[Problems, RunControllers^{C}] =
      controllers.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))
    operation match
      case RunOperations.Start =>
        authorizer
          .lend(Grant.ResearchWrite, caller.principal) {
            for
              controller <- available
              creator <- RequestedCreator.of(caller, Creation.Requested(input.createdBy, input.via))
              result <- controller.start(input, caller.principal)(using creator)
            yield result
          }
          .flatten
      case RunOperations.ListRuns =>
        authorizer
          .lend(Grant.ResearchRead, caller.principal)(available.flatMap(_.listed(input)))
          .flatten
      case RunOperations.Show =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(available.flatMap(_.show(input))).flatten
      case RunOperations.State =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(available.flatMap(_.state(input))).flatten
      case RunOperations.Compare =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(available.flatMap(_.compare(input.toVector))).flatten
      case RunOperations.Status =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(available.flatMap(_.status(input))).flatten
      case RunOperations.Counts =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(available.flatMap(_.counts(input.toVector))).flatten
      case RunOperations.Pause =>
        authorizer
          .lend(Grant.ResearchWrite, caller.principal) {
            for
              controller <- available; creator <- RequestedCreator.of(caller);
              result <- controller.control(input, Engine.Action.Pause, RunInfo.Resume(None, None))(using creator)
            yield result
          }
          .flatten
      case RunOperations.Resume =>
        authorizer
          .lend(Grant.ResearchWrite, caller.principal) {
            for
              controller <- available; creator <- RequestedCreator.of(caller);
              result <- controller.control(input._1, Engine.Action.Resume, input._2)(using creator)
            yield result
          }
          .flatten
      case RunOperations.Cancel =>
        authorizer
          .lend(Grant.ResearchWrite, caller.principal) {
            for
              controller <- available; creator <- RequestedCreator.of(caller);
              result <- controller.control(input, Engine.Action.Cancel, RunInfo.Resume(None, None))(using creator)
            yield result
          }
          .flatten
