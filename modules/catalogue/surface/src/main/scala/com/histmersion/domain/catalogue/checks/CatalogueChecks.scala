package com.histmersion
package domain.catalogue.checks

import api.catalogue.checks.CatalogueCheck
import domain.catalogue.events.{EventsControllers, EventService}
import domain.catalogue.places.{PlaceCheckService, PointAreas}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.checks.{Checks, Fixed, LintReport, Rule}
import util.data.registry.Contribution

final class CatalogueChecks(events: EventService, places: PlaceCheckService) extends Checks:
  def owner: Contribution.Owner = Contribution.Owner("catalogue")

  def served: Vector[Rule.Name] = CatalogueChecks.rules.map(CatalogueChecks.named)

  def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Vector[LintReport]] =
    CatalogueChecks.rules
      .filter(rule => rules.contains(CatalogueChecks.named(rule)))
      .foldLeft[Either[Problems, Vector[LintReport]]](Right(Vector.empty)) { (done, rule) =>
        done.flatMap(reports => reported(rule, limit).map(reports :+ _))
      }

  private def listed(rule: CatalogueCheck.Rule, found: Vector[LintReport.Item], limit: LintReport.Limit): LintReport =
    LintReport.listed(CatalogueChecks.named(rule), LintReport.Description.lift.carried(rule.description), found, limit)

  private def reported(rule: CatalogueCheck.Rule, limit: LintReport.Limit)(using
      Granted.CatalogueRead
  ): Either[Problems, LintReport] =
    rule match
      case CatalogueCheck.Rule.PlaceKind =>
        places
          .proposals()
          .map(found =>
            listed(
              rule,
              found.map(proposal =>
                LintReport
                  .Item(LintReport.Target.lift.carried(proposal.id), LintReport.Detail.lift.carried(proposal.detail))
              ),
              limit
            )
          )
      case CatalogueCheck.Rule.PlaceGridPoint =>
        places
          .relocations()
          .map(found =>
            listed(
              rule,
              found
                .map(move =>
                  LintReport.Item(LintReport.Target.lift.carried(move.id), LintReport.Detail.lift.carried(move.detail))
                ),
              limit
            )
          )
      case CatalogueCheck.Rule.PlaceImportedPointArea =>
        places
          .pointAreas(PointAreas.Count.lift.carried(limit))
          .map(listing =>
            LintReport(
              rule = CatalogueChecks.named(rule),
              description = LintReport.Description.lift.carried(rule.description),
              count = LintReport.Count.lift.carried(listing.count),
              items = listing.items.map(found =>
                LintReport
                  .Item(LintReport.Target.lift.carried(found.target), LintReport.Detail.lift.carried(found.detail))
              )
            )
          )
      case CatalogueCheck.Rule.EventCorrectionConflict =>
        events.correctionConflicts.map { found =>
          listed(
            rule,
            found
              .map(EventsControllers.Conflict.of)
              .map(conflict =>
                LintReport.Item(
                  LintReport.Target.lift.carried(conflict.target),
                  LintReport.Detail.lift.carried(conflict.detail)
                )
              ),
            limit
          )
        }

  def fix(rule: Rule.Name)(using
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite
  ): Either[Problems, Fixed] =
    CatalogueChecks.rules.find(known => CatalogueChecks.named(known) == rule) match
      case Some(CatalogueCheck.Rule.PlaceKind) =>
        places
          .reclassify()
          .map(done =>
            CatalogueChecks.fixed(
              Fixed.Line.lift.carried(done.line),
              Vector(
                Fixed.Counter.PlacesReclassified -> Fixed.Count.lift.carried(done.reclassified),
                Fixed.Counter.PlacesMerged -> Fixed.Count.lift.carried(done.merged)
              )
            )
          )
      case Some(CatalogueCheck.Rule.PlaceGridPoint) =>
        places
          .relocate()
          .map(moved =>
            CatalogueChecks.fixed(
              Fixed.Line.lift.carried(PlaceCheckService.relocatedLine(moved)),
              Vector(Fixed.Counter.PlacesRelocated -> Fixed.Count.lift.carried(moved))
            )
          )
      case Some(CatalogueCheck.Rule.PlaceImportedPointArea) =>
        places
          .removePointAreas()
          .map(removal =>
            CatalogueChecks.fixed(
              Fixed.Line.lift.carried(removal.line),
              Vector(
                Fixed.Counter.PointAreasRemoved -> Fixed.Count.lift.carried(removal.removed),
                Fixed.Counter.PointAreasRemaining -> Fixed.Count.lift.carried(removal.remaining)
              )
            )
          )
      case Some(CatalogueCheck.Rule.EventCorrectionConflict) | None => Right(Fixed.none)

object CatalogueChecks:
  def rules: Vector[CatalogueCheck.Rule] = CatalogueCheck.Rule.values.toVector

  def named(rule: CatalogueCheck.Rule): Rule.Name = rule match
    case CatalogueCheck.Rule.PlaceKind               => Rule.Name("place-kind")
    case CatalogueCheck.Rule.PlaceGridPoint          => Rule.Name("place-grid-point")
    case CatalogueCheck.Rule.PlaceImportedPointArea  => Rule.Name("place-imported-point-area")
    case CatalogueCheck.Rule.EventCorrectionConflict => Rule.Name("event-correction-conflict")

  def conflicts: Rule.Name = named(CatalogueCheck.Rule.EventCorrectionConflict)

  private def fixed(line: Fixed.Line, tallies: Vector[(Fixed.Counter, Fixed.Count)]): Fixed =
    Fixed(applied = Vector(line), tallies = tallies.map(entry => Fixed.Tally(entry._1, entry._2)))
