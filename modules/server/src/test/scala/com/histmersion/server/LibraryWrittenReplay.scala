package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import scala.util.Try

object LibraryWrittenReplay:
  enum Expected:
    case Same
    case Without(fields: Set[String], reason: String)
    case SameStatus(reason: String)
    case NotYet(reason: String)

  def expected(step: String): Expected = step match
    case put if put.startsWith("put ") && !put.startsWith("put refused") =>
      Expected.Without(
        Set("formatting", "illustration", "creator", "uid"),
        "formatting is the checks' (W4), illustration media's (M7), a REST write's creator without createdBy M9's " +
          "attribution (migration.md §6); master named a uid by its record's last name, after the renames and " +
          "deletes later in its run (W3)"
      )
    case "put refused: a bad citekey" | "put refused: an unknown key" | "put refused: an edge from another source" =>
      Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text (migration.md §6)")
    case "put refused: strict, a formatting error"       => Expected.NotYet("the strict gate: the formatting rules, W4")
    case places if places.startsWith("places ")          => Expected.NotYet("the places imports: catalogue, M6")
    case "article citing alpha, its short form, epsilon" => Expected.NotYet("articles: research, M5")
    case media if media.startsWith("figures ") || media.startsWith("asset link") =>
      Expected.NotYet("figures and asset links: media, M7")
    case catalogue
        if catalogue.startsWith("attestation") || catalogue.startsWith("event") ||
          catalogue.startsWith("a place") =>
      Expected.NotYet("attestations, events and places: catalogue, M6")
    case _ => Expected.NotYet("goals and tasks: automation, M9")

  def counted: Map[String, Int] = Map("without" -> 5, "status" -> 3, "not yet" -> 19)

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
