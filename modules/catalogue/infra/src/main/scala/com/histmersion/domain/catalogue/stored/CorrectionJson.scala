package com.histmersion
package domain.catalogue.stored

import domain.catalogue.events.Event
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.json.NewtypeJson.given
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

import java.nio.charset.StandardCharsets.UTF_8

object CorrectionJson:
  final case class TimeSpanJson(
      notBefore: Option[Year],
      beginBy: Option[Year],
      endFrom: Option[Year],
      notAfter: Option[Year]
  ) derives KindlingsJsonValueCodec

  private def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("corrections"), column = column))

  def carried(value: Event.Correction.Value): Either[Problems, String] =
    written(value).map(document => storedText(readFromString[Json](document)))

  private def storedText(value: Json): String = value match
    case Json.Obj(fields) =>
      fields.fields
        .sortBy((key, _) => (key.getBytes(UTF_8).length, key))
        .map((key, value) => s"${writeToString(key)}: ${storedText(value)}")
        .mkString("{", ", ", "}")
    case Json.Arr(values) => values.map(storedText).mkString("[", ", ", "]")
    case Json.Num(number) => number.toBigDecimal.fold(writeToString(value))(_.bigDecimal.toPlainString)
    case Json.Null | Json.Bool(_) | Json.Str(_) => writeToString(value)

  def decoded(
      field: Event.Correction.Field,
      document: String,
      column: Schema.Column
  ): Either[Problems, Event.Correction.Value] =
    try
      field match
        case Event.Correction.Field.Label => Right(Event.Correction.Value.Label(readFromString[Event.Label](document)))
        case Event.Correction.Field.Kind  => Right(Event.Correction.Value.Kind(readFromString[Event.Kind](document)))
        case Event.Correction.Field.Historicity =>
          Right(Event.Correction.Value.Historicity(readFromString[Event.Historicity](document)))
        case Event.Correction.Field.Description =>
          readFromString[Json](document) match
            case Json.Null      => Right(Event.Correction.Value.Description(None))
            case Json.Str(text) => Right(Event.Correction.Value.Description(Some(Event.Description.lifted(text))))
            case Json.Bool(_) | Json.Num(_) | Json.Arr(_) | Json.Obj(_) => Left(unreadable(column))
        case Event.Correction.Field.TimeSpan =>
          val span = readFromString[TimeSpanJson](document)
          Right(
            Event.Correction.Value.TimeSpan(
              Event.TimeSpan(
                notBefore = span.notBefore,
                beginBy = span.beginBy,
                endFrom = span.endFrom,
                notAfter = span.notAfter
              )
            )
          )
        case Event.Correction.Field.Geometry =>
          readFromString[Json](document) match
            case Json.Null       => Right(Event.Correction.Value.Geometry(None))
            case Json.Str(text)  => Right(Event.Correction.Value.Geometry(Some(Event.Geometry.lifted(text))))
            case found: Json.Obj =>
              Right(Event.Correction.Value.Geometry(Some(Event.Geometry.lifted(writeToString[Json](found)))))
            case Json.Bool(_) | Json.Num(_) | Json.Arr(_) => Left(unreadable(column))
    catch case _: JsonReaderException => Left(unreadable(column))

  def written(value: Event.Correction.Value): Either[Problems, String] =
    value match
      case Event.Correction.Value.Label(label)                   => Right(writeToString(label))
      case Event.Correction.Value.Kind(kind)                     => Right(writeToString(kind))
      case Event.Correction.Value.Historicity(historicity)       => Right(writeToString(historicity))
      case Event.Correction.Value.Description(None)              => Right(writeToString[Json](Json.Null))
      case Event.Correction.Value.Description(Some(description)) => Right(writeToString(description))
      case Event.Correction.Value.TimeSpan(span)                 =>
        Right(
          writeToString(
            TimeSpanJson(
              notBefore = span.notBefore,
              beginBy = span.beginBy,
              endFrom = span.endFrom,
              notAfter = span.notAfter
            )
          )
        )
      case Event.Correction.Value.Geometry(None)           => Right(writeToString[Json](Json.Null))
      case Event.Correction.Value.Geometry(Some(geometry)) =>
        try Right(writeToString(readFromString[Json](Event.Geometry.rawOf(geometry))))
        catch case _: JsonReaderException => Left(unreadable(Schema.Column("value")))
