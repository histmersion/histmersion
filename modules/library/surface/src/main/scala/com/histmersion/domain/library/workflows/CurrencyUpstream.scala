package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunService
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{Discovery, Work}
import operations.grant.{Authorizer, Grant}
import util.runtime.Live

final class CurrencyUpstream(discovery: Discovery, authorizer: Authorizer, settings: Live[CurrencyCheck.Settings])
    extends CurrencyCheck.Upstream:
  def assess(run: RunService.Record, targets: Vector[CurrencyCheck.Target]): Vector[CurrencyCheck.Checked] =
    targets
      .filter(_.doi.nonEmpty)
      .map(target =>
        CurrencyCheck.Checked(target, reading(run)(discovery.checked(Work.Written.lift.carried(target.citekey))))
      )

  def followups(run: RunService.Record, targets: Vector[CurrencyCheck.Target]): Vector[CurrencyCheck.Citing] =
    targets
      .filter(_.doi.nonEmpty)
      .map(target =>
        CurrencyCheck.Citing(
          target,
          reading(run)(
            discovery.proposed(Work.Written.lift.carried(target.citekey), None, Some(settings.current.followups))
          )
        )
      )

  private def reading[A](run: RunService.Record)(
      work: Granted.LibraryRead ?=> Either[Problems, A]
  ): Either[Problems, A] =
    authorizer.lend(Grant.LibraryRead, run.row.starter.getOrElse(Principal.Anonymous))(work).flatten
