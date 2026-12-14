package com.histmersion
package domain.media.figures

import api.media.figures.FigureLicenceFill
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems

import io.scalaland.chimney.dsl.*

final class LicenceControllers(figures: FigureService):
  def fill(apply: Option[FigureLicenceFill.Apply], creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, FigureLicenceFill] =
    val mode = if apply.contains(FigureLicenceFill.Apply(literal = true)) then FigureService.Mode.Apply
    else FigureService.Mode.Preview
    figures.fillLicences(mode, creator).map { report =>
      FigureLicenceFill(
        candidates = FigureLicenceFill.Count.lift.carried(report.candidates),
        updated = FigureLicenceFill.Count.lift.carried(report.updated),
        applied = if report.mode == FigureService.Mode.Apply then FigureLicenceFill.Apply(literal = true)
        else FigureLicenceFill.Apply(literal = false),
        bySource = report.bySource.map(tally =>
          tally
            .into[FigureLicenceFill.Tally]
            .withFieldComputed(_.key, tally => FigureLicenceFill.Source.lift.carried(tally.source))
            .withFieldComputed(_.n, tally => FigureLicenceFill.Count.lift.carried(tally.count))
            .withFieldConst(_.allowed, FigureLicenceFill.Allowed(literal = true))
            .transform
        )
      )
    }
