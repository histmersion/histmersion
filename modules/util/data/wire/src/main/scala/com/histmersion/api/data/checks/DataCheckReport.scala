package com.histmersion
package api.data.checks

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class DataCheckReport(
    target: DataCheckReport.Text,
    role: DataCheckReport.Role,
    schema: Vector[DataCheckReport.Name],
    tables: Vector[DataCheckReport.Table],
    problems: Vector[DataCheckReport.Problem],
    verdict: DataCheckReport.Verdict
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object DataCheckReport:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Long, Pure]

  final case class Role(login: Name, access: Access, writable: Vector[Name])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Access derives KindlingsJsonValueCodec, KindlingsSchema:
    case SelectOnly, Writes

  final case class Table(name: Name, owner: Option[Name], rows: Option[Count], reader: Reader)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Reader derives KindlingsJsonValueCodec, KindlingsSchema:
    case RowType, CountOnly, Unread

  final case class Problem(
      kind: Kind,
      table: Option[Name],
      column: Option[Name],
      key: Option[Text],
      before: Option[Text],
      after: Option[Text],
      count: Option[Count],
      detail: Option[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Kind derives KindlingsJsonValueCodec, KindlingsSchema:
    case CorrectableSpan, UncorrectableSpan, Refused, Unreadable, WritableRole, Unowned, Missing

  enum Verdict derives KindlingsJsonValueCodec, KindlingsSchema:
    case Clean, Problems
