package com.histmersion
package util.data.checks.handlers

import api.data.checks.LintOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.data.checks.CheckControllers

final class CheckHandlers(controllers: CheckControllers, authorizer: Authorizer) extends Handlers[LintOperations]:
  def answer[I, O](operation: LintOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case LintOperations.Report =>
        authorizer
          .lend(Grant.SettingsRead, principal)(
            authorizer.lend(Grant.LibraryRead, principal)(
              authorizer.lend(Grant.ResearchRead, principal)(
                authorizer.lend(Grant.CatalogueRead, principal)(
                  authorizer.lend(Grant.MediaRead, principal)(controllers.report(input))
                )
              )
            )
          )
          .flatten
          .flatten
          .flatten
          .flatten
          .flatten
      case LintOperations.Fix =>
        authorizer
          .lend(Grant.SettingsWrite, principal)(
            authorizer.lend(Grant.LibraryWrite, principal)(
              authorizer.lend(Grant.ResearchWrite, principal)(
                authorizer.lend(Grant.CatalogueWrite, principal)(controllers.fix(input))
              )
            )
          )
          .flatten
          .flatten
          .flatten
          .flatten
