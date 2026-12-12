package com.histmersion
package domain.library.collections

import api.library.collections.CollectionsOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class Routes(controllers: CollectionsControllers, authorizer: Authorizer) extends Handlers[CollectionsOperations]:
  def answer[I, O](operation: CollectionsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case CollectionsOperations.CalibreReceive =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.receive(input)).flatten
      case CollectionsOperations.CalibreAudit =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.auditLocal(input)).flatten
      case CollectionsOperations.Audit =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.audit(input)).flatten
      case CollectionsOperations.UpdateAll =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.updateAll(input._1, input._2)).flatten
      case CollectionsOperations.List => authorizer.lend(Grant.LibraryRead, principal)(controllers.list).flatten
      case CollectionsOperations.Info => authorizer.lend(Grant.LibraryRead, principal)(controllers.info(input)).flatten
      case CollectionsOperations.Search =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.search(input)).flatten
      case CollectionsOperations.Import =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.imported(input._1, input._2)).flatten
      case CollectionsOperations.Link =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.link(input._1, input._2)).flatten
      case CollectionsOperations.Push =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.push(input._1, input._2)).flatten
      case CollectionsOperations.Update =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.update(input._1, input._2)).flatten
      case CollectionsOperations.SetFields =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.set(input._1, input._2)).flatten
      case CollectionsOperations.Gaps =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.gaps(input._1, input._2)).flatten
      case CollectionsOperations.Sync =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.sync(input._1, input._2)).flatten
      case CollectionsOperations.CalibreGaps =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.pending(input)).flatten
      case CollectionsOperations.CalibreMeta =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.meta(input)).flatten
      case CollectionsOperations.CalibrePushed =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.recorded(input)).flatten
      case CollectionsOperations.ArchiveSearch =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.archiveSearch(input._1, input._2)).flatten
      case CollectionsOperations.ArchiveInfo =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.archiveInfo(input)).flatten
      case CollectionsOperations.ArchiveImport =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.archiveImport(input)).flatten
