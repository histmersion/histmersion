package com.histmersion.util.jobs.stored

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final case class StoredEntry(group: StoredEntry.Group, `case`: StoredEntry.Case, data: Json, text: StoredEntry.Text)
    derives KindlingsJsonValueCodec

object StoredEntry:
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
        Option.when(read.nonEmpty)(read)
      }
    catch case _: JsonReaderException => None
