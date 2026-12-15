package com.histmersion
package api.media.figures

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class FigureLicenceFill(
    candidates: FigureLicenceFill.Count,
    updated: FigureLicenceFill.Count,
    applied: FigureLicenceFill.Apply,
    bySource: Vector[FigureLicenceFill.Tally]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object FigureLicenceFill:
  final case class Tally(key: Source, n: Count, allowed: Allowed) derives KindlingsJsonValueCodec, KindlingsSchema

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Source = Source.T
  object Source extends Newtype[String, Pure]

  type Apply = Apply.T
  object Apply extends Newtype[Boolean, Pure]

  type Allowed = Allowed.T
  object Allowed extends Newtype[Boolean, Pure]

  def markdown(report: FigureLicenceFill): Markdown =
    val mode = if report.applied == Apply(literal = true) then s"${report.updated.shown} updated"
    else "dry run — nothing changed"
    Markdown.lines(
      Vector(s"${report.candidates.shown} figure licence(s) can be filled; $mode.") ++
        report.bySource.map(tally => s"- ${tally.key.shown}: ${tally.n.shown}")
    )
