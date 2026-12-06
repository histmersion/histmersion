package com.histmersion.util.jobs.stored

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import com.histmersion.kernel.Newtype
import com.histmersion.util.jobs.Job
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final case class StoredEntry(group: StoredEntry.Group, `case`: StoredEntry.Case, data: Json, text: StoredEntry.Text)
    derives KindlingsJsonValueCodec

object StoredEntry:
  private given KindlingsJsonValueCodec[Vector[StoredEntry]] = KindlingsJsonValueCodec.derived

  private type Document = Document.T
  private object Document extends Newtype[String, Pure]:
    def json(data: Document): Json = readFromString[Json](unwrap(data))
    def data(json: Json): Job.Error.Data =
      val written: Document = carry(writeToString(json))
      Job.Error.Data.lift.carried(written)

  def errors(document: Option[String]): Option[Vector[Job.Error]] = document match
    case None       => Some(Vector.empty)
    case Some(text) =>
      entries(text).map(
        _.map(entry =>
          Job.Error(
            Job.Error.Group.lift.carried(entry.group),
            Job.Error.Code.lift.carried(entry.`case`),
            Document.data(entry.data),
            Job.Error.Text.lift.carried(entry.text)
          )
        )
      )

  def written(errors: Vector[Job.Error]): Option[String] = Option.when(errors.nonEmpty) {
    writeToString(
      errors.map(error =>
        StoredEntry(
          Group.lift.carried(error.group),
          Case.lift.carried(error.code),
          Document.json(Document.lift.carried(error.data)),
          Text.lift.carried(error.text)
        )
      )
    )
  }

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
