package com.histmersion
package domain.library

import api.library.LibraryOperations
import api.library.sources.Source as WireSource
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.formatting.FormatControllers
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, Presentation}

final class LibraryHandlers(
    controllers: LibraryControllers,
    writing: WritingControllers,
    formatting: FormatControllers,
    authorizer: Authorizer,
    presentation: Presentation[WireSource.Shown] = Presentation.unchanged
) extends Handlers[LibraryOperations]:
  def answer[I, O](operation: LibraryOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: LibraryOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case LibraryOperations.ShowView =>
        authorizer
          .lend(Grant.LibraryRead, principal)(
            controllers.view(input._1, input._2, input._3, input._4, input._5, input._6)
          )
          .flatten
      case LibraryOperations.ShowSource =>
        authorizer.lend(Grant.LibraryRead, principal)(presentation.read(controllers.source(input._1, input._2))).flatten
      case LibraryOperations.ShowPassages =>
        authorizer
          .lend(Grant.LibraryRead, principal)(
            controllers.passages(input._1, input._2, input._3, input._4, input._5)
          )
          .flatten
      case LibraryOperations.ExportSource =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.exported(input)).flatten
      case LibraryOperations.Citekeys =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.citekeys).flatten
      case LibraryOperations.Aliases =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.aliases).flatten
      case LibraryOperations.Neighbors =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.neighbors(input._1, input._2)).flatten
      case LibraryOperations.ShowGraph =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.graph(input._1, input._2)).flatten
      case LibraryOperations.ShowContradictions =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.contradictions(input._1, input._2)).flatten
      case LibraryOperations.PutSource =>
        authorizer
          .lend(Grant.LibraryWrite, principal)(presentation.write(writing.put(input._1, input._2, input._3, caller)))
          .flatten
      case LibraryOperations.PatchSource =>
        authorizer
          .lend(Grant.LibraryWrite, principal)(presentation.write(writing.patch(input._1, input._2, input._3, caller)))
          .flatten
      case LibraryOperations.LintSource =>
        authorizer.lend(Grant.LibraryRead, principal)(formatting.lint(input)).flatten
      case LibraryOperations.FixSourceFormat =>
        authorizer.lend(Grant.LibraryWrite, principal)(formatting.fix(input, caller)).flatten
      case LibraryOperations.ResolveEdges =>
        authorizer.lend(Grant.LibraryWrite, principal)(writing.resolve(caller)).flatten
      case LibraryOperations.RenameSource =>
        authorizer.lend(Grant.LibraryWrite, principal)(writing.rename(input._1, input._2, caller)).flatten
      case LibraryOperations.DeleteSource =>
        authorizer.lend(Grant.LibraryWrite, principal)(writing.delete(input._1, input._2, caller)).flatten
      case LibraryOperations.ImportSource =>
        authorizer
          .lend(Grant.LibraryWrite, principal) {
            if input.figures.exists(_.nonEmpty) then
              authorizer.lend(Grant.MediaWrite, principal)(writing.importedWithFigures(input, caller)).flatten
            else writing.imported(input, caller)
          }
          .flatten
