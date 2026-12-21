package com.histmersion
package util.jobs.stored

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final case class StoredEntry(group: StoredEntry.Group, `case`: StoredEntry.Case, data: Json, text: StoredEntry.Text)
    derives KindlingsJsonValueCodec

object StoredEntry:
  def written(entries: Vector[StoredEntry]): RunJobs.Entries =
    RunJobs.Entries.of(
      writeToString(entries.map(_.modify(_.data).using(ordered)))(using
        summon[KindlingsJsonValueCodec[Vector[StoredEntry]]]
      )
    )

  def canonical(document: String): Option[RunJobs.Entries] = entries(document).map(written)

  private def ordered(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.toMap.toVector.sortBy(_._1).map((name, value) => name -> ordered(value))))
    case Json.Arr(values) => Json.Arr(values.map(ordered))
    case Json.Num(number) =>
      number.toBigDecimal.fold(value)(amount => Json.fromBigDecimal(BigDecimal(amount.bigDecimal.stripTrailingZeros)))
    case other => other

  type Group = Group.T
  object Group extends Newtype[String, Pure]

  type Case = Case.T
  object Case extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  def entries(document: String): Option[Vector[StoredEntry]] =
    try
      readFromString[Json](document).asArray.flatMap { elements =>
        val read = elements.map(element => readFromString[StoredEntry](writeToString(element)))
        Option.when(
          read.nonEmpty && read.forall(entry =>
            Option(entry).exists(value =>
              Option(value.group).isDefined && Option(value.`case`).isDefined &&
                Option(value.text).isDefined && Option(value.data).isDefined
            )
          )
        )(read)
      }
    catch case _: JsonReaderException => None
