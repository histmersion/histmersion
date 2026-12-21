package com.histmersion
package domain.automation.stored

import domain.automation.agents.StepAttempt
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final private[automation] case class Failure(
    group: Failure.Group,
    `case`: Failure.Case,
    data: Json,
    text: StepAttempt.Error
) derives KindlingsJsonValueCodec

private[automation] object Failure:
  type Group = Group.T
  object Group extends Newtype[String, Pure]

  type Case = Case.T
  object Case extends Newtype[String, Pure]

  type Document = Document.T
  object Document extends Newtype[String, Pure]:
    private[stored] def parsed(written: String): Document = carry(written)

    def of(error: StepAttempt.Error): Document =
      carry(
        writeToString(
          Vector(
            Failure(
              Group("Stored"),
              Case("Unrecognised"),
              Json.obj("text" -> readFromString[Json](writeToString(error))),
              error
            )
          )
        )(using summon[KindlingsJsonValueCodec[Vector[Failure]]])
      )

    def read(document: Document): Option[StepAttempt.Error] =
      try
        val entries = readFromString[Vector[Failure]](unwrap(document))(using
          summon[KindlingsJsonValueCodec[Vector[Failure]]]
        )
        Option.when(entries.nonEmpty)(StepAttempt.Error.combined(entries.map(_.text)))
      catch case _: JsonReaderException => None
