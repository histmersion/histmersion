//> using scala 3.10.2-RC2
//> using dep com.github.plokhotnyuk.jsoniter-scala::jsoniter-scala-core:2.43.0
//> using dep com.kubuszok::kindlings-jsoniter-json:0.4.1

import java.nio.file.{Files, Path}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

@main def verdict(reports: String*): Unit =
  reports.foreach: report =>
    val path = Path.of(report)
    val summary =
      if !Files.exists(path) then "no report"
      else
        val json = readFromString[Json](Files.readString(path))
        val statuses = Verdict.records(json).map(Verdict.describe)
        statuses.groupBy(identity).toList.sortBy(_._1).map((k, v) => s"$k x${v.size}").mkString(", ")
    println(s"${path.getFileName}: $summary")

object Verdict:
  def records(json: Json): List[Json] =
    json.asObject.flatMap(_.toMap.get("stainless")).flatMap(_.asArray).toList.flatten.flatMap: component =>
      component.asArray.toList.flatMap:
        case Vector(name, body) if name.asString.contains("verification") =>
          body.asArray.flatMap(_.headOption).flatMap(_.asArray).toList.flatten
        case _ => Nil

  def describe(record: Json): String =
    val fields = record.asObject.map(_.toMap).getOrElse(Map.empty)
    val kind = fields.get("kind").flatMap(_.asString).getOrElse("?")
    val status = fields.get("status").flatMap(_.asObject).flatMap(_.toMap.keys.headOption).getOrElse("?")
    s"$status[$kind]"
