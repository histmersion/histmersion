package com.histmersion
package domain.automation.models

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec

object JsonAnswer:
  def of[A](answerShape: Answer.Shape)(using JsonValueCodec[A]): Answer[A] =
    new Answer[A]:
      def shape: Answer.Shape = answerShape
      def decode(text: Message.Text): Either[Answer.Decoding, A] =
        if text.blank then Left(Answer.Decoding.NotJson(Answer.Reason("exhausted input")))
        else
          val written = Message.Text.written(text)
          for
            document <- parsed(written).left.map(Answer.Decoding.NotJson(_))
            _ <- required(answerShape.schema).find(field => !present(document, field)) match
              case Some(field) =>
                Left(Answer.Decoding.Mismatch(Answer.Path.of(s".$field"), Answer.Reason("missing required field")))
              case None => Right(())
            answer <- typed[A](written).left.map(Answer.Decoding.Mismatch(Answer.Path(""), _))
          yield answer

  private def parsed(written: String): Either[Answer.Reason, Json] =
    try Right(readFromString(written)(using JsonCodec.jsonValueCodec))
    catch case _: JsonReaderException => Left(Answer.Reason("unreadable JSON"))

  private def typed[A](written: String)(using JsonValueCodec[A]): Either[Answer.Reason, A] =
    try Right(readFromString[A](written))
    catch case _: JsonReaderException => Left(Answer.Reason("not the answer's shape"))

  private def required(schema: Answer.Schema): Vector[String] =
    parsed(Answer.Schema.written(schema)).toOption
      .flatMap(_.asObject)
      .flatMap(_.fields.collectFirst { case ("required", Json.Arr(names)) => names })
      .fold(Vector.empty)(_.toVector.collect { case Json.Str(name) => name })

  private def present(document: Json, field: String): Boolean =
    document.asObject.exists(_.fields.exists((name, _) => name == field))
