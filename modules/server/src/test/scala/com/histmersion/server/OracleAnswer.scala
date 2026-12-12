package com.histmersion
package server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec

import scala.util.Try
import scala.util.matching.Regex

final case class OracleAnswer(names: Map[String, String]):
  private val statusLine: Regex = "^(\\d{3}) (.*)$".r
  private val uid: Regex =
    "\\b[A-Z]-[0-9a-f]{8}\\b|[0-9a-f]{64}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r
  private val time: Regex = "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}(?::?\\d{2})?)?".r
  private val day: Regex = "\\b\\d{4}-\\d{2}-\\d{2}\\b".r
  private val duration: Regex = "(\"(?:durationMs|elapsedMs|tookMillis|ageSeconds)\" ?: ?)\\d+".r
  private val millis: Regex = "· \\d+ ms".r
  private val bundle: Regex = "app\\.bundle\\.js\\?v=[0-9a-f]*".r

  def of(status: Int, body: String): String =
    s"$status $body".linesIterator
      .map { line =>
        statusLine.findFirstMatchIn(line) match
          case Some(found) => s"${OracleAnswer.text(found.group(1))} ${json(OracleAnswer.text(found.group(2)))}"
          case None        => normalised(line)
      }
      .mkString("", "\n", if body.endsWith("\n") then "\n" else "")

  def tool(answer: String): String = normalised(answer)

  private def json(text: String): String =
    Try(readFromString(text)(using JsonCodec.jsonValueCodec)).toOption match
      case Some(parsed) => normalised(OracleAnswer.laidOut(OracleAnswer.sorted(parsed)))
      case None         => normalised(text)

  private def normalised(text: String): String =
    val named = uid.replaceAllIn(
      bundle.replaceAllIn(text, "app.bundle.js?v=BUILD"),
      found =>
        val matched = OracleAnswer.text(found.matched)
        Regex.quoteReplacement(names.getOrElse(matched, if matched.length != 36 then matched else "UUID"))
    )
    val timed = duration.replaceAllIn(time.replaceAllIn(named, "TS"), "$1N")
    millis.replaceAllIn(day.replaceAllIn(timed, "DAY"), "· N ms")

object OracleAnswer:
  final case class Block(name: String, answer: String)

  private def text(found: String | Null): String = found match
    case written: String => written
    case _               => ""

  def blocks(file: String): Vector[Block] =
    file
      .stripSuffix("\n")
      .split("\n(?=== )")
      .toVector
      .filter(_.startsWith("== "))
      .map { block =>
        val (heading, answer) = block.span(_ != '\n')
        Block(name = heading.drop(3), answer = answer.drop(1))
      }

  def without(answer: String, keys: Set[String]): String =
    val (status, body) = answer.splitAt(4)
    Try(readFromString(body)(using JsonCodec.jsonValueCodec)).toOption match
      case Some(Json.Obj(fields)) =>
        status + laidOut(Json.Obj(JsonObject(fields.fields.filterNot((key, _) => keys.contains(key)))))
      case _ => answer

  def withoutTables(names: Set[String]): String -> String = answer =>
    val (status, body) = answer.splitAt(4)
    def unlisted(table: Json): Boolean =
      table.asObject.flatMap(_("name")).flatMap(_.asString).exists(names.contains)
    Try(readFromString(body)(using JsonCodec.jsonValueCodec)).toOption match
      case Some(Json.Obj(fields)) =>
        val kept = fields.fields.map {
          case ("tables", Json.Arr(tables)) => "tables" -> Json.Arr(tables.filterNot(unlisted))
          case other                        => other
        }
        status + laidOut(Json.Obj(JsonObject(kept)))
      case _ => answer

  def names(table: String): Map[String, String] =
    table.linesIterator
      .map(_.split("\t", 2).toList)
      .collect { case uid :: name :: Nil => uid -> name }
      .toMap

  def sorted(json: Json): Json = json match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.sortBy(_._1).map((key, value) => key -> sorted(value))))
    case Json.Arr(values) => Json.Arr(values.map(sorted))
    case other            => other

  def laidOut(json: Json): String =
    val out = StringBuilder()
    def indent(depth: Int): Unit =
      val _ = out.append("  " * depth)
    def go(value: Json, depth: Int): Unit = value match
      case Json.Arr(values) if values.isEmpty =>
        out.append("[\n")
        indent(depth)
        out.append(']')
      case Json.Arr(values) =>
        out.append("[\n")
        values.zipWithIndex.foreach { (element, index) =>
          if index > 0 then out.append(",\n")
          indent(depth + 1)
          go(element, depth + 1)
        }
        out.append('\n')
        indent(depth)
        out.append(']')
      case Json.Obj(fields) if fields.isEmpty =>
        out.append("{\n")
        indent(depth + 1)
        out.append('\n')
        indent(depth)
        out.append('}')
      case Json.Obj(fields) =>
        out.append("{\n")
        fields.fields.zipWithIndex.foreach { case ((key, element), index) =>
          if index > 0 then out.append(",\n")
          indent(depth + 1)
          val _ = out.append(written(Json.fromString(key))).append(" : ")
          go(element, depth + 1)
        }
        out.append('\n')
        indent(depth)
        out.append('}')
      case other =>
        val _ = out.append(written(other))
    go(json, 0)
    out.toString

  private def written(json: Json): String = writeToString(json)(using JsonCodec.jsonValueCodec)
