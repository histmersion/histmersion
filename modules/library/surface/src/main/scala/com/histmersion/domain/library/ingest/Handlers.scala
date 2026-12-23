package com.histmersion
package domain.library.ingest

import api.library.ingest.IngestOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers as OperationHandlers, RequestedCreator}

final class Handlers(controllers: Controllers, authorizer: Authorizer) extends OperationHandlers[IngestOperations]:
  def answer[I, O](operation: IngestOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: IngestOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case IngestOperations.Local =>
        RequestedCreator
          .of(caller)
          .flatMap(creator => authorizer.lend(Grant.LibraryWrite, principal)(controllers.local(input, creator)).flatten)
      case IngestOperations.Upload =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer
              .lend(Grant.LibraryWrite, principal)(
                controllers.upload(
                  input._1._1,
                  input._1._2,
                  input._1._3,
                  input._1._4,
                  input._1._5,
                  input._1._6,
                  input._2,
                  creator
                )
              )
              .flatten
          )
      case IngestOperations.Reocr =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.reocr(input._1, input._2, creator)).flatten
          )
      case IngestOperations.Original =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.original(input)).flatten
