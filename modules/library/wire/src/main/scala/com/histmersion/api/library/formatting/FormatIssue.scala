package com.histmersion
package api.library.formatting

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class FormatIssue(
    rule: FormatRule,
    severity: FormatIssue.Severity,
    field: FormatIssue.Field,
    line: FormatIssue.Line,
    column: FormatIssue.Column,
    excerpt: FormatIssue.Excerpt,
    message: FormatIssue.Message,
    fix: Option[FormatIssue.Fix]
) derives CanEqual,
      KindlingsJsonValueCodec,
      KindlingsSchema

object FormatIssue:
  enum Severity derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("error") case Error
    @named("warning") case Warning

  enum Field derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("body") case Body
    @named("summary") case Summary
    @named("notes") case Notes

  type Line = Line.T
  object Line extends Newtype[Int, Pure]
  type Column = Column.T
  object Column extends Newtype[Int, Pure]
  type Excerpt = Excerpt.T
  object Excerpt extends Newtype[String, Pure]
  type Message = Message.T
  object Message extends Newtype[String, Pure]
  type Fix = Fix.T
  object Fix extends Newtype[String, Pure]
