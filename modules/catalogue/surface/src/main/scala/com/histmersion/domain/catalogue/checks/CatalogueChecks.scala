package com.histmersion
package domain.catalogue.checks

import api.catalogue.checks.CatalogueCheck
import domain.catalogue.events.{EventsControllers, EventService}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.checks.{Checks, Fixed, LintReport, Rule}
import util.data.registry.Contribution

final class CatalogueChecks(events: EventService) extends Checks:
  def owner: Contribution.Owner = Contribution.Owner("catalogue")

  def served: Vector[Rule.Name] = Vector(CatalogueChecks.conflicts)

  def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Vector[LintReport]] =
    if !rules.contains(CatalogueChecks.conflicts) then Right(Vector.empty)
    else
      events.correctionConflicts.map { found =>
        val items = found
          .map(EventsControllers.Conflict.of)
          .map(conflict =>
            LintReport
              .Item(LintReport.Target.lift.carried(conflict.target), LintReport.Detail.lift.carried(conflict.detail))
          )
        Vector(
          LintReport.listed(
            CatalogueChecks.conflicts,
            LintReport.Description.lift.carried(CatalogueCheck.Rule.EventCorrectionConflict.description),
            items,
            limit
          )
        )
      }

  def fix(rule: Rule.Name)(using
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite
  ): Either[Problems, Fixed] = Right(Fixed.none)

object CatalogueChecks:
  def conflicts: Rule.Name = Rule.Name("event-correction-conflict")
