package com.histmersion
package server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec

import scala.util.Try

object LibraryWrittenReplay:
  enum Expected:
    case Same
    case Without(fields: Set[String], reason: String)
    case SameStatus(reason: String)
    case NotYet(reason: String)

  def trimmed(answer: String, keys: Set[String]): String =
    val (status, body) = answer.splitAt(4)
    Try(readFromString(body)(using JsonCodec.jsonValueCodec)).toOption
      .fold(answer)(parsed => status + OracleAnswer.laidOut(dropped(parsed, keys)))

  private def dropped(json: Json, keys: Set[String]): Json = json match
    case Json.Obj(fields) =>
      Json.Obj(
        JsonObject(
          fields.fields.filterNot((key, _) => keys.contains(key)).map((key, value) => key -> dropped(value, keys))
        )
      )
    case Json.Arr(values) => Json.Arr(values.map(dropped(_, keys)))
    case other            => other
