package com.histmersion
package api.library.formatting

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class FormatReport(
    subject: FormatReport.Subject,
    issues: Vector[FormatIssue],
    fixed: Vector[FormatReport.Fixed],
    text: Option[FormatReport.Text]
) derives CanEqual,
      KindlingsJsonValueCodec,
      KindlingsSchema

object FormatReport:
  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]
  type Fixed = Fixed.T
  object Fixed extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
