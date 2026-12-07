package com.histmersion.domain.library.ingest

import com.histmersion.api.library.ingest.IngestOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers as OperationHandlers

final class Handlers(controllers: Controllers, authorizer: Authorizer) extends OperationHandlers[IngestOperations]:
  def answer[I, O](operation: IngestOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case IngestOperations.Upload =>
        authorizer
          .lend(Grant.LibraryWrite, principal)(controllers.upload(input._1, input._2, input._3, input._4, input._5))
          .flatten
      case IngestOperations.Reocr =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.reocr(input._1, input._2)).flatten
      case IngestOperations.Original =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.original(input)).flatten
