package com.histmersion
package util.data.checks.handlers

import api.data.checks.{Lint, LintOperations}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}
import util.data.checks.{CheckControllers, Subjects}

final class CheckHandlers(controllers: CheckControllers, subjects: Subjects, authorizer: Authorizer)
    extends Handlers[LintOperations]:
  def answer[I, O](operation: LintOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: LintOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case LintOperations.Report =>
        authorizer.lend(Grant.SettingsRead, principal)(reading(principal)(controllers.report(input))).flatten
      case LintOperations.Fix =>
        authorizer.lend(Grant.SettingsWrite, principal)(writing(principal)(controllers.fix(input))).flatten
      case LintOperations.Tool => tool(input, caller)

  private def tool(asked: Lint.Asked, caller: Caller): Either[Problems, Lint.Answer] =
    val principal = caller.principal
    val repair = asked.fix.getOrElse(Lint.Repair(literal = false))
    val rules = asked.rules.getOrElse(Vector.empty)
    val answered = (asked.article, asked.source) match
      case (Some(slug), _)    => subjects.article(slug, repair, caller)
      case (None, Some(cite)) => subjects.source(cite, repair, caller)
      case (None, None)       =>
        repair
          .chosen(
            repairing = authorizer
              .lend(Grant.SettingsWrite, principal)(
                reading(principal)(writing(principal)(controllers.repaired(rules)))
              )
              .flatten,
            reading = authorizer
              .lend(Grant.SettingsRead, principal)(reading(principal)(controllers.report(rules)))
              .flatten
          )
          .map(Lint.markdown)
    answered.map(markdown => Lint.Answer(Lint.Text.of(markdown)))

  private def reading[A](principal: Principal)(
      work: (Granted.LibraryRead, Granted.ResearchRead, Granted.CatalogueRead, Granted.MediaRead) ?=> Either[
        Problems,
        A
      ]
  ): Either[Problems, A] =
    authorizer
      .lend(Grant.LibraryRead, principal)(
        authorizer.lend(Grant.ResearchRead, principal)(
          authorizer.lend(Grant.CatalogueRead, principal)(authorizer.lend(Grant.MediaRead, principal)(work))
        )
      )
      .flatten
      .flatten
      .flatten
      .flatten

  private def writing[A](principal: Principal)(
      work: (Granted.LibraryWrite, Granted.ResearchWrite, Granted.CatalogueWrite) ?=> Either[Problems, A]
  ): Either[Problems, A] =
    authorizer
      .lend(Grant.LibraryWrite, principal)(
        authorizer.lend(Grant.ResearchWrite, principal)(authorizer.lend(Grant.CatalogueWrite, principal)(work))
      )
      .flatten
      .flatten
      .flatten
