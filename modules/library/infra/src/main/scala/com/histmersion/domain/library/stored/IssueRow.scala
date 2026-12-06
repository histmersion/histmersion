package com.histmersion.domain.library.stored

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.domain.library.acquisition.AcquisitionIssue
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final case class IssueRow(
    group: AcquisitionIssue.Group,
    `case`: AcquisitionIssue.Kind,
    text: AcquisitionIssue.Text,
    data: Json
) derives KindlingsJsonValueCodec:
  def issue: AcquisitionIssue = AcquisitionIssue(group, `case`, text, IssueRow.value(data))

object IssueRow:
  private def value(json: Json): AcquisitionIssue.Value = json match
    case Json.Null        => AcquisitionIssue.Value.Empty
    case Json.Bool(true)  => AcquisitionIssue.Value.True
    case Json.Bool(false) => AcquisitionIssue.Value.False
    case Json.Str(text)   => AcquisitionIssue.Value.Text(AcquisitionIssue.Text.decoded(text))
    case Json.Num(number) => AcquisitionIssue.Value.Number(AcquisitionIssue.Number.decoded(number.toString))
    case Json.Arr(values) => AcquisitionIssue.Value.Items(values.map(value))
    case Json.Obj(fields) =>
      AcquisitionIssue.Value.Fields(
        fields.fields.map((key, field) => AcquisitionIssue.Key.decoded(key) -> value(field))
      )

  private def json(value: AcquisitionIssue.Value): Json = value match
    case AcquisitionIssue.Value.Empty          => Json.Null
    case AcquisitionIssue.Value.True           => Json.True
    case AcquisitionIssue.Value.False          => Json.False
    case AcquisitionIssue.Value.Text(text)     => readFromString[Json](writeToString(text))
    case AcquisitionIssue.Value.Number(number) => readFromString[Json](readFromString[String](writeToString(number)))
    case AcquisitionIssue.Value.Items(values)  => Json.fromValues(values.map(json))
    case AcquisitionIssue.Value.Fields(values) =>
      Json.obj(values.map((key, field) => readFromString[String](writeToString(key)) -> json(field))*)

  def of(issue: AcquisitionIssue): IssueRow = IssueRow(issue.group, issue.kind, issue.text, json(issue.data))
