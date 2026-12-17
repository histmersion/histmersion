package com.histmersion
package domain.library.checks

import api.catalogue.checks.CatalogueCheck
import domain.catalogue.gazetteer.{FindingCheck, FindingCheckService}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.checks.{Fixed, LintReport, Rule}

final class PlacementChecks(findings: FindingCheckService):
  def served: Vector[Rule.Name] = PlacementChecks.rules.map(PlacementChecks.named)

  def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
      Granted.CatalogueRead
  ): Either[Problems, Vector[LintReport]] =
    PlacementChecks.rules
      .filter(rule => rules.contains(PlacementChecks.named(rule)))
      .foldLeft[Either[Problems, Vector[LintReport]]](Right(Vector.empty)) { (done, rule) =>
        done.flatMap(reports => reported(rule, limit).map(reports :+ _))
      }

  private def item(target: FindingCheck.Citekey, detail: FindingCheck.Detail): LintReport.Item =
    LintReport.Item(LintReport.Target.lift.carried(target), LintReport.Detail.lift.carried(detail))

  private def listed(
      rule: CatalogueCheck.Placement,
      found: Vector[LintReport.Item],
      limit: LintReport.Limit
  ): LintReport =
    LintReport.listed(PlacementChecks.named(rule), LintReport.Description.lift.carried(rule.description), found, limit)

  private def reported(rule: CatalogueCheck.Placement, limit: LintReport.Limit)(using
      Granted.CatalogueRead
  ): Either[Problems, LintReport] = rule match
    case CatalogueCheck.Placement.FindingGeocode =>
      findings.moves().map(found => listed(rule, found.map(move => item(move.located.citekey, move.detail)), limit))
    case CatalogueCheck.Placement.FindingUnplaced =>
      findings
        .placements()
        .map(found => listed(rule, found.map(placement => item(placement.named.citekey, placement.detail)), limit))
    case CatalogueCheck.Placement.FindingPlaceholder =>
      findings
        .placeholders()
        .map(found => listed(rule, found.map(placeholder => item(placeholder.citekey, placeholder.detail)), limit))

  def fix(rule: Rule.Name)(using Granted.CatalogueWrite): Either[Problems, Fixed] =
    PlacementChecks.rules.find(known => PlacementChecks.named(known) == rule) match
      case Some(CatalogueCheck.Placement.FindingGeocode) =>
        findings
          .regeocode()
          .map(moved =>
            Fixed(
              applied = Vector(Fixed.Line.lift.carried(FindingCheck.regeocoded(moved))),
              tallies = Vector(Fixed.Tally(Fixed.Counter.FindingsRegeocoded, Fixed.Count.lift.carried(moved)))
            )
          )
      case Some(CatalogueCheck.Placement.FindingUnplaced) =>
        findings
          .place()
          .map(placed =>
            Fixed(
              applied = Vector(Fixed.Line.lift.carried(FindingCheck.placed(placed))),
              tallies = Vector(Fixed.Tally(Fixed.Counter.FindingsPlaced, Fixed.Count.lift.carried(placed)))
            )
          )
      case Some(CatalogueCheck.Placement.FindingPlaceholder) | None => Right(Fixed.none)

object PlacementChecks:
  def rules: Vector[CatalogueCheck.Placement] = CatalogueCheck.Placement.values.toVector

  def named(rule: CatalogueCheck.Placement): Rule.Name = rule match
    case CatalogueCheck.Placement.FindingGeocode     => Rule.Name("finding-geocode")
    case CatalogueCheck.Placement.FindingUnplaced    => Rule.Name("finding-unplaced")
    case CatalogueCheck.Placement.FindingPlaceholder => Rule.Name("finding-placeholder")
