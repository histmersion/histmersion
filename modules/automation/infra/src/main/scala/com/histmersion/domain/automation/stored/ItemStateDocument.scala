package com.histmersion
package domain.automation.stored

import domain.automation.managers.Manager
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import io.github.iltotore.iron.constraint.any.Pure

private[automation] object ItemStateDocument:
  def read(document: String): Either[Problems, Manager.Item.State] =
    members(document).map(present =>
      Text.state(writeToString(Json.Obj(JsonObject(present)))(using JsonCodec.jsonValueCodec))
    )

  def keys(state: Manager.Item.State): Either[Problems, Vector[Manager.Item.StateKey]] =
    members(Text.document(state)).map(_.map((key, _) => Text.key(key)))

  def written(state: Manager.Item.State): String = Text.document(state)

  private def members(document: String): Either[Problems, Vector[(String, Json)]] =
    try
      readFromString(document)(using JsonCodec.jsonValueCodec) match
        case Json.Obj(fields) =>
          Right(fields.fields.toVector.filter {
            case (_, Json.Null) => false
            case _              => true
          })
        case _ => Left(unreadable)
    catch case _: JsonReaderException => Left(unreadable)

  private def unreadable: Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_items"), Schema.Column("state")))

  private object Text extends Newtype[String, Pure]:
    private[ItemStateDocument] def state(document: String): Manager.Item.State =
      Manager.Item.State.lift.carried(carry(document))
    private[ItemStateDocument] def key(name: String): Manager.Item.StateKey =
      Manager.Item.StateKey.lift.carried(carry(name))
    private[ItemStateDocument] def document(state: Manager.Item.State): String = unwrap(lift.carried(state))
