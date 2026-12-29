package com.histmersion
package domain.personal

import api.personal.PersonalOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

final class MarksHandlers(controllers: MarksControllers, authorizer: Authorizer) extends Handlers[PersonalOperations]:
  override def answerFrom[I, O](operation: PersonalOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case PersonalOperations.AddBookmark =>
        authorizer.lend(Grant.PersonalWrite, caller.principal)(controllers.addBookmark(input, caller)).flatten
      case PersonalOperations.AddNote =>
        authorizer.lend(Grant.PersonalWrite, caller.principal)(controllers.addNote(input, caller)).flatten
      case PersonalOperations.Bookmarks | PersonalOperations.EditBookmark | PersonalOperations.RemoveBookmark |
          PersonalOperations.Notes | PersonalOperations.ShowNote | PersonalOperations.EditNote |
          PersonalOperations.RemoveNote | PersonalOperations.Reading | PersonalOperations.MarkRead |
          PersonalOperations.MarkOpened | PersonalOperations.Unread | PersonalOperations.MarkSeen |
          PersonalOperations.Counters =>
        answer(operation, input, caller.principal)

  def answer[I, O](operation: PersonalOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case PersonalOperations.Bookmarks =>
        authorizer
          .lend(Grant.PersonalRead, principal)(controllers.bookmarks(input._1, input._2, input._3))
          .flatten
      case PersonalOperations.AddBookmark =>
        authorizer
          .lend(Grant.PersonalWrite, principal)(controllers.addBookmark(input, Caller.direct(principal)))
          .flatten
      case PersonalOperations.EditBookmark =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.editBookmark(input._1, input._2)).flatten
      case PersonalOperations.RemoveBookmark =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.removeBookmark(input)).flatten
      case PersonalOperations.Notes =>
        authorizer
          .lend(Grant.PersonalRead, principal)(controllers.notes(input._1, input._2, input._3, input._4))
          .flatten
      case PersonalOperations.ShowNote =>
        authorizer.lend(Grant.PersonalRead, principal)(controllers.showNote(input)).flatten
      case PersonalOperations.AddNote =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.addNote(input, Caller.direct(principal))).flatten
      case PersonalOperations.EditNote =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.editNote(input._1, input._2)).flatten
      case PersonalOperations.RemoveNote =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.removeNote(input)).flatten
      case PersonalOperations.Reading =>
        authorizer.lend(Grant.PersonalRead, principal)(controllers.reading(input._1, input._2, input._3)).flatten
      case PersonalOperations.MarkRead =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.markRead(input)).flatten
      case PersonalOperations.MarkOpened =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.markOpened(input)).flatten
      case PersonalOperations.Unread =>
        authorizer.lend(Grant.PersonalRead, principal)(controllers.unread(input._1, input._2, input._3)).flatten
      case PersonalOperations.MarkSeen =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.markSeen(input._1, input._2)).flatten
      case PersonalOperations.Counters =>
        authorizer.lend(Grant.PersonalRead, principal)(controllers.counters).flatten
