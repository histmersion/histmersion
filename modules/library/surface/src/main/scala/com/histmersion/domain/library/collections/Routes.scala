package com.histmersion
package domain.library.collections

import api.library.collections.CollectionsOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class Routes(controllers: CollectionsControllers, authorizer: Authorizer) extends Handlers[CollectionsOperations]:
  def answer[I, O](operation: CollectionsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: CollectionsOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case CollectionsOperations.CalibreReceive =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.receive(input)).flatten
          )
      case CollectionsOperations.CalibreAudit =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.auditLocal(input)).flatten
      case CollectionsOperations.Audit =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.audit(input)).flatten
      case CollectionsOperations.UpdateAll =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.updateAll(input._1, input._2)).flatten
          )
      case CollectionsOperations.List => authorizer.lend(Grant.LibraryRead, principal)(controllers.list).flatten
      case CollectionsOperations.Info => authorizer.lend(Grant.LibraryRead, principal)(controllers.info(input)).flatten
      case CollectionsOperations.Search =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.search(input)).flatten
      case CollectionsOperations.Import =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.imported(input._1, input._2)).flatten
          )
      case CollectionsOperations.Link =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.link(input._1, input._2)).flatten
          )
      case CollectionsOperations.Push =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.push(input._1, input._2)).flatten
          )
      case CollectionsOperations.Update =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.update(input._1, input._2)).flatten
          )
      case CollectionsOperations.SetFields =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.set(input._1, input._2)).flatten
          )
      case CollectionsOperations.Gaps =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.gaps(input._1, input._2)).flatten
      case CollectionsOperations.Sync =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.sync(input._1, input._2)).flatten
          )
      case CollectionsOperations.CalibreGaps =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.pending(input)).flatten
      case CollectionsOperations.CalibreMeta =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.meta(input)).flatten
      case CollectionsOperations.CalibrePushed =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.recorded(input)).flatten
          )
      case CollectionsOperations.ArchiveSearch =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.archiveSearch(input._1, input._2)).flatten
      case CollectionsOperations.ArchiveInfo =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.archiveInfo(input)).flatten
      case CollectionsOperations.ArchiveImport =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.archiveImport(input)).flatten
          )
