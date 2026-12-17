package com.histmersion
package util.data.checks

import api.data.checks.Lint
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.runtime.Live

final class LintControllers(checks: LintService, limit: Live[LintReport.Limit]):
  def rules: Vector[Lint.Name] = checks.rules.map(Lint.Name.lift.carried(_))

  def report(rules: Vector[Lint.Name])(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Lint] =
    checks
      .report(rules.map(Rule.Name.lift.carried(_)), limit.current)
      .map(reports => Lint(rules = reports.map(LintControllers.wire), fixed = Vector.empty))

  def fix(rules: Vector[Lint.Name])(using
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite
  ): Either[Problems, Lint.Fixed] =
    checks.fix(rules.map(Rule.Name.lift.carried(_))).map(LintControllers.wire)

  def repaired(rules: Vector[Lint.Name])(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead,
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite
  ): Either[Problems, Lint] =
    for
      fixed <- fix(rules)
      found <- report(rules)
    yield Lint(rules = found.rules, fixed = fixed.applied)

object LintControllers:
  private def wire(report: LintReport): Lint.Rule =
    Lint.Rule(
      rule = Lint.Name.lift.carried(report.rule),
      description = Lint.Description.lift.carried(report.description),
      count = Lint.Count.lift.carried(report.count),
      items = report.items.map(item =>
        Lint.Item(citekey = Lint.Target.lift.carried(item.target), detail = Lint.Detail.lift.carried(item.detail))
      )
    )

  private def wire(fixed: Fixed): Lint.Fixed =
    def total(counter: Fixed.Counter): Lint.Count = Lint.Count.lift.carried(fixed.total(counter))
    Lint.Fixed(
      applied = fixed.applied.map(Lint.Applied.lift.carried(_)),
      edgesResolved = total(Fixed.Counter.EdgesResolved),
      sourcesReindexed = total(Fixed.Counter.SourcesReindexed),
      chunksWritten = total(Fixed.Counter.ChunksWritten),
      remaining = total(Fixed.Counter.Remaining),
      findingsRegeocoded = total(Fixed.Counter.FindingsRegeocoded),
      findingsPlaced = total(Fixed.Counter.FindingsPlaced),
      placesReclassified = total(Fixed.Counter.PlacesReclassified),
      placesMerged = total(Fixed.Counter.PlacesMerged),
      placesRelocated = total(Fixed.Counter.PlacesRelocated),
      pointAreasRemoved = total(Fixed.Counter.PointAreasRemoved),
      pointAreasRemaining = total(Fixed.Counter.PointAreasRemaining)
    )
