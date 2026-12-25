package com.histmersion
package domain.library.stored

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.acquisition.{Work, Worklist}
import domain.library.managers.IngestBacklog
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

object OaWorkDocument extends IngestBacklog.States:
  final private case class Row(
      doi: Work.Doi,
      title: Work.Title,
      year: Option[Year],
      authors: Vector[Work.Author],
      venue: Option[Work.Venue],
      goals: Vector[Goal.Slug],
      why: IngestBacklog.Why,
      foundBy: Option[IngestBacklog.FoundBy],
      acquireText: Option[Worklist.Text]
  ) derives KindlingsJsonValueCodec

  def read(state: Manager.Item.State): Either[Problems, IngestBacklog.Parked] =
    members(Text.document(state)).flatMap(found =>
      found.find(_._1 == key).map(_._2) match
        case None        => Left(unreadable)
        case Some(value) =>
          try
            Right(
              readFromString[Row](writeToString(value)(using JsonCodec.jsonValueCodec))
                .transformInto[IngestBacklog.Parked]
            )
          catch case _: JsonReaderException => Left(unreadable)
    )

  def written(state: Manager.Item.State, parked: IngestBacklog.Parked): Manager.Item.State =
    val kept = members(Text.document(state)).getOrElse(Vector.empty).filterNot(_._1 == OaWorkDocument.key)
    val value = readFromString[Json](writeToString(parked.transformInto[Row]))(using JsonCodec.jsonValueCodec)
    Text.state(
      writeToString(Json.Obj(JsonObject(kept :+ (OaWorkDocument.key -> value))))(using JsonCodec.jsonValueCodec)
    )

  private def key: String = "oa"

  private def members(document: String): Either[Problems, Vector[(String, Json)]] =
    try
      readFromString(document)(using JsonCodec.jsonValueCodec) match
        case Json.Obj(fields) => Right(fields.fields.toVector)
        case _                => Left(unreadable)
    catch case _: JsonReaderException => Left(unreadable)

  private def unreadable: Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_items"), Schema.Column("state")))

  private object Text extends Newtype[String, Pure]:
    private[OaWorkDocument] def state(document: String): Manager.Item.State =
      Manager.Item.State.lift.carried(carry(document))
    private[OaWorkDocument] def document(state: Manager.Item.State): String = unwrap(lift.carried(state))
