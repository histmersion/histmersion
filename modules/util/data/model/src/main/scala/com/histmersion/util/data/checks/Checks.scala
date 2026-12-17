package com.histmersion
package util.data.checks

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.registry.Contribution

trait Checks:
  def owner: Contribution.Owner
  def served: Vector[Rule.Name]
  def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Vector[LintReport]]
  def fix(
      rule: Rule.Name
  )(using Granted.LibraryWrite, Granted.ResearchWrite, Granted.CatalogueWrite): Either[Problems, Fixed]
