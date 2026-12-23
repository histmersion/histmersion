package com.histmersion
package operations.registry

import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.json.NewtypeJson
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.circe.Json
import io.circe.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import sttp.apispec.circe.*
import sttp.tapir.Schema
import sttp.tapir.docs.apispec.schema.TapirSchemaToJsonSchema

type ToolInput = ToolInput.T
object ToolInput extends Newtype[String, Pure]:
  def document[A](schema: Schema[A]): ToolInput =
    carry(TapirSchemaToJsonSchema(schema, markOptionsAsNullable = true).asJson.noSpaces)

  def named[A](schema: Schema[A]): ToolInput =
    carry(TapirSchemaToJsonSchema(schema, markOptionsAsNullable = true).asJson.mapObject(_.remove("$schema")).noSpaces)

  def of[A](using derived: KindlingsSchema[A]): ToolInput =
    val top = untitled(TapirSchemaToJsonSchema(derived.schema, markOptionsAsNullable = true).asJson)
      .mapObject(_.remove("$schema"))
    carry(
      top
        .mapObject(fields =>
          fields("$defs")
            .flatMap(_.asObject)
            .fold(fields)(defs => fields.add("$defs", Json.fromJsonObject(defs.mapValues(untitled))))
        )
        .noSpaces
    )

  def read[A](arguments: String)(using codec: JsonValueCodec[A]): Either[Problems, A] =
    try Right(readFromString[A](arguments))
    catch
      case _: JsonReaderException =>
        Left(
          NonEmptyVector.one(
            Undecodable(
              input = Undecodable.Input("arguments"),
              failure = Undecodable.Failure.Unreadable(Undecodable.Sent.said(arguments))
            )
          )
        )

  def word[E](text: String)(using codec: JsonValueCodec[E]): Option[E] =
    try Some(readFromString[E](writeToString(text)(using NewtypeJson.string)))
    catch case _: JsonReaderException => None

  private def untitled(json: Json): Json = json.mapObject(_.remove("title"))
