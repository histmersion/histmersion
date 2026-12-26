package com.histmersion
package domain.library.checks

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.search.{SourcePlaces, SourcePlacesService}
import kernel.boundary.text.Show.shown
import util.data.checks.{Fixed, LintReport, Rule}

final class SourcePlacesChecks(places: SourcePlacesService):
  def served: Vector[Rule.Name] = Vector(SourcePlacesChecks.rule)

  def report(rules: Vector[Rule.Name], limit: LintReport.Limit): Either[Problems, Vector[LintReport]] =
    if !rules.contains(SourcePlacesChecks.rule) then Right(Vector.empty)
    else
      places.drift.map(found =>
        Vector(
          LintReport.listed(
            SourcePlacesChecks.rule,
            SourcePlacesChecks.description,
            found.map(SourcePlacesChecks.item),
            limit
          )
        )
      )

  def fix(rule: Rule.Name)(using Granted.LibraryRepair): Either[Problems, Fixed] =
    if rule != SourcePlacesChecks.rule then Right(Fixed.none)
    else
      places.drift.flatMap(found =>
        if found.isEmpty then Right(Fixed.none)
        else
          places.rebuild.map(rebuilt => Fixed(applied = Vector(SourcePlacesChecks.rebuiltLine(rebuilt)), Vector.empty))
      )

object SourcePlacesChecks:
  def rule: Rule.Name = Rule.Name("source-places-current")

  private def description: LintReport.Description =
    LintReport.Description(
      "sources whose stored places differ from their findings' places — `lint --fix` rebuilds the places facet's table"
    )

  private def item(drift: SourcePlaces.Drift): LintReport.Item =
    LintReport.Item(
      LintReport.Target.lift.carried(drift.citekey),
      LintReport.Detail.lift.carried(
        CheckControllers.Line.of(
          s"${drift.missing.shown} place(s) missing, ${drift.stale.shown} stale, ${drift.labels.shown} label count(s) off"
        )
      )
    )

  private def rebuiltLine(rebuilt: SourcePlaces.Rebuilt): Fixed.Line =
    Fixed.Line.lift.carried(
      CheckControllers.Line.of(s"source-places: rebuilt ${rebuilt.links.shown} source-place link(s)")
    )
