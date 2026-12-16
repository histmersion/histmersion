package com.histmersion
package server

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Base64
import java.util.zip.GZIPInputStream

import scala.annotation.tailrec

final class AutomationCapture private (root: String, entries: Map[String, Array[Byte]]):
  def stored(name: String): Array[Byte] = AutomationCapture.stored(root = root, name = name)

  def bytes(name: String): Array[Byte] =
    require(
      name == "scenario.json" || name == "provenance.json" || name.matches("[0-9a-f]{64}\\.json"),
      "unsafe M9 capture reference"
    )
    entries.getOrElse(name, stored(name))

  def document(name: String): Json = DataOracle.json(String(bytes(name), UTF_8))

  def inputs: Vector[(String, Array[Byte])] = entries.toVector.sortBy(_._1)

  def files: Vector[(String, String)] =
    val manifest = document("provenance.json")
    val named = DataOracle
      .field(manifest, "artifacts")
      .asObject
      .getOrElse(throw IllegalArgumentException("missing named M9 artifacts"))
      .fields
      .map((name, value) =>
        name -> value.asString.getOrElse(throw IllegalArgumentException("invalid M9 artifact hash"))
      )
    AutomationCapture.strings(manifest, "content").map(name => name -> name.stripSuffix(".json")) ++ named

  def expand(value: Json): Json = value match
    case Json.Obj(fields) if fields.fields.size == 1 && fields("input").isDefined =>
      val name = DataOracle.text(value, "input")
      require(name.matches("[0-9a-f]{64}\\.json"), "unsafe M9 input reference")
      val content = bytes(name)
      require(DataOracle.digest(content) == name.stripSuffix(".json"), "M9 input hash differs")
      expand(DataOracle.json(String(content, UTF_8)))
    case Json.Obj(fields) if fields.fields.size == 1 && fields("$m9Text").isDefined =>
      Json.fromString(
        DataOracle
          .array(value, "$m9Text")
          .map(part => expand(part).asString.getOrElse(throw IllegalArgumentException("invalid M9 text chunk")))
          .mkString
      )
    case Json.Obj(fields) if fields.fields.size == 1 && fields("$m9List").isDefined =>
      Json.fromValues(
        DataOracle
          .array(value, "$m9List")
          .flatMap(part => expand(part).asArray.getOrElse(throw IllegalArgumentException("invalid M9 list chunk")))
      )
    case Json.Obj(fields) =>
      Json.fromJsonObject(JsonObject.fromIterable(fields.fields.map((name, entry) => name -> expand(entry))))
    case Json.Arr(values) => Json.fromValues(values.map(expand))
    case other            => other

  def events: Vector[Json] =
    val scenario = document("scenario.json")
    (DataOracle.array(scenario, "records") ++ DataOracle.array(scenario, "states"))
      .sortBy(AutomationCapture.number(_, "index"))

  def summaries: Vector[Map[String, Json]] =
    @tailrec def loop(
        remaining: List[Json],
        known: Map[Int, Map[String, Json]],
        reversed: List[Map[String, Json]]
    ): Vector[Map[String, Json]] = remaining match
      case Nil           => reversed.reverse.toVector
      case state :: rest =>
        val before = DataOracle.field(state, "previous") match
          case Json.Null => Map.empty[String, Json]
          case previous  =>
            val index = previous.asNumber
              .flatMap(_.toInt)
              .getOrElse(throw IllegalArgumentException("invalid M9 prior state"))
            known.getOrElse(index, throw IllegalArgumentException("missing M9 prior state"))
        val changes = DataOracle
          .field(state, "tables")
          .asObject
          .getOrElse(throw IllegalArgumentException("missing M9 table digests"))
          .fields
          .map((table, digest) => table -> expand(digest))
          .toMap
        val after = (before -- AutomationCapture.strings(state, "removed_tables")) ++ changes
        val json = Json.fromJsonObject(JsonObject.fromIterable(after.toVector.sortBy(_._1)))
        require(after.size == AutomationCapture.number(state, "table_count"), "M9 table coverage differs")
        require(
          DataOracle.digest(writeToString(json)(using JsonCodec.jsonValueCodec) + "\n") ==
            DataOracle.text(state, "summary_sha256"),
          "M9 full row-digest state differs"
        )
        loop(rest, known.updated(AutomationCapture.number(state, "index"), after), after :: reversed)
    loop(DataOracle.array(document("scenario.json"), "states").toList, Map.empty, Nil)

object AutomationCapture:
  def stored(root: String, name: String): Array[Byte] =
    require(root.matches("(?:[a-z0-9_-]+/)*"), "unsafe M9 capture root")
    require(
      name == "scenario.json" || name == "provenance.json" || name == "archive.json" ||
        name.matches("[0-9a-f]{64}\\.json"),
      "unsafe M9 capture reference"
    )
    DataOracle.resource(s"m9/capture/$root$name").getBytes(UTF_8)

  def open(root: String): AutomationCapture =
    val wrapper = DataOracle.json(String(stored(root = root, name = "scenario.json"), UTF_8))
    val inputs =
      if DataOracle.text(wrapper, "format") != "causal-automation-archive-v1" then Map.empty[String, Array[Byte]]
      else
        require(DataOracle.text(wrapper, "archive") == "archive.json", "unsafe M9 archive reference")
        val envelope = DataOracle.json(String(stored(root = root, name = "archive.json"), UTF_8))
        val compressed = Base64.getDecoder.decode(DataOracle.text(envelope, "gzip"))
        val stream = GZIPInputStream(ByteArrayInputStream(compressed))
        val decoded = try stream.readNBytes(64000001)
        finally stream.close()
        require(decoded.length <= 64000000, "M9 archive expands beyond its bounded input size")
        val entries = DataOracle.array(DataOracle.json(String(decoded, UTF_8)), "entries")
        val retained = entries.map { entry =>
          val name = DataOracle.text(entry, "path")
          name -> DataOracle.text(entry, "value").getBytes(UTF_8)
        }.toMap
        require(
          retained.size == entries.size && retained.size == number(wrapper, "inputs"),
          "M9 archive inventory differs"
        )
        require(
          retained
            .get("scenario.json")
            .exists(content => DataOracle.digest(content) == DataOracle.text(wrapper, "sha256")),
          "M9 archive scenario hash differs"
        )
        retained.foreach { (name, content) =>
          require(
            name == "scenario.json" ||
              (name.matches("[0-9a-f]{64}\\.json") && DataOracle.digest(content) == name.stripSuffix(".json")),
            "M9 archived input hash differs"
          )
        }
        retained
    new AutomationCapture(root, inputs)

  def number(record: Json, name: String): Int = DataOracle
    .field(record, name)
    .asNumber
    .flatMap(_.toInt)
    .getOrElse(throw IllegalArgumentException(s"invalid M9 capture $name"))

  def strings(record: Json, name: String): Vector[String] = DataOracle
    .array(record, name)
    .map(_.asString.getOrElse(throw IllegalArgumentException(s"invalid M9 $name")))
