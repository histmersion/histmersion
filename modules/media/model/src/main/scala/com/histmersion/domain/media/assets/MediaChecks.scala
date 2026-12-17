package com.histmersion
package domain.media.assets

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.checks.{Checks, Fixed, LintReport, Rule}
import util.data.registry.Contribution

final class MediaChecks(licences: LicenceCheck) extends Checks:
  def owner: Contribution.Owner = Contribution.Owner("media")

  def served: Vector[Rule.Name] = Vector(LicenceCheck.rule)

  def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Vector[LintReport]] =
    if !rules.contains(LicenceCheck.rule) then Right(Vector.empty)
    else
      licences.gaps.map(gaps =>
        Vector(
          LintReport.listed(
            LicenceCheck.rule,
            LintReport.Description.lift.carried(LicenceCheck.description),
            gaps.map(gap =>
              LintReport.Item(LintReport.Target.lift.carried(gap.item), LintReport.Detail.lift.carried(gap.detail))
            ),
            limit
          )
        )
      )

  def fix(rule: Rule.Name)(using
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite
  ): Either[Problems, Fixed] = Right(Fixed.none)
