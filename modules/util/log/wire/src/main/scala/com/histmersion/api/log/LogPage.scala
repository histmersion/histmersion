package com.histmersion
package api.log

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class LogPage(events: Vector[LogEvent], next: Option[LogPage.Cursor], origin: LogPage.Origin)
    derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object LogPage:
  type Cursor = Cursor.T
  object Cursor extends Newtype[String, Pure]

  enum Origin derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual:
    case Database, File

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Bound = Bound.T
  object Bound extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type From = From.T
  object From extends Newtype[String, Pure]

  final case class Asked(
      trace: Option[LogEvent.Trace],
      label: Option[LogEvent.Label],
      job: Option[LogEvent.Key],
      run: Option[LogEvent.Key],
      source: Option[LogEvent.Key],
      problem: Option[LogEvent.ProblemId],
      kind: Option[Kind],
      since: Option[Bound],
      until: Option[Bound],
      limit: Option[Limit],
      before: Option[Cursor],
      from: Option[From]
  ) derives CanEqual
