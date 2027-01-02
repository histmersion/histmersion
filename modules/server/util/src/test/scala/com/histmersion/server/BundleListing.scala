package com.histmersion
package server

import hearth.kindlings.jsoniterjson.{Json, JsonObject}

import java.lang.Long as JavaLong
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

import scala.annotation.tailrec

object BundleListing:
  final case class Entry(path: String, data: Vector[Byte], declared: Long, padding: Int):
    def text: String = ByteFixture.text(data)

    def framed: Boolean =
      declared >= 0L && declared <= largest && data.size.toLong == declared && padding.toLong == padded(declared)

  def largest: Long = 1048576L

  def padded(size: Long): Long = (512L - size % 512L) % 512L

  def entries(bundle: Vector[Byte]): Vector[Entry] =
    ByteFixture.gunzipped(bundle) { input =>
      @tailrec def loop(found: Vector[Entry]): Vector[Entry] =
        val header = input.readNBytes(512)
        if header.length < 512 || header.forall(_ == 0) then found
        else
          val name = String(header, 0, 100, UTF_8).takeWhile(_ != 0)
          val prefix = String(header, 345, 155, UTF_8).takeWhile(_ != 0)
          val size = JavaLong.parseLong(String(header, 124, 12, UTF_8).trim.takeWhile(_ != 0), 8)
          val data = input.readNBytes(size.toInt).toVector
          val padding = input.readNBytes(padded(size).toInt).length
          loop(found :+ Entry(if prefix.isEmpty then name else s"$prefix/$name", data, size, padding))
      loop(Vector.empty)
    }

  def names(bundle: Vector[Byte], instance: String): Map[String, String] =
    val instances = entries(bundle)
      .filter(_.path == "manifest.json")
      .map(entry => DataOracle.text(DataOracle.field(DataOracle.json(entry.text), "instance"), "id"))
      .map(_ -> s"instance:$instance")
      .toMap
    val parsed = entries(bundle).collect {
      case entry if entry.path.endsWith(".ndjson") =>
        entry.path -> entry.text.linesIterator.filter(_.nonEmpty).map(DataOracle.json).toVector
    }.toMap
    def rows(file: String): Vector[Json] = parsed.getOrElse(s"entities/$file.ndjson", Vector.empty)
    val citekeys = rows("sources").map(row => DataOracle.text(row, "uid") -> DataOracle.text(row, "citekey")).toMap
    def cited(row: Json): Vector[String] = citekeys.get(DataOracle.text(row, "sourceUid")).toVector
    val plain = Vector(
      ("sources", "source", "citekey"),
      ("findings", "finding", "id"),
      ("articles", "article", "slug"),
      ("events", "event", "id"),
      ("goals", "goal", "slug"),
      ("places", "place", "id"),
      ("periods", "period", "id"),
      ("tombstones", "tombstone", "kind")
    ).flatMap((file, noun, field) =>
      rows(file).map(row => DataOracle.text(row, "uid") -> s"$noun:${DataOracle.text(row, field)}")
    )
    val assets = rows("assets").flatMap(row =>
      cited(row).map(citekey => DataOracle.text(row, "uid") -> s"asset:$citekey/${DataOracle.text(row, "name")}")
    )
    val attestations = rows("attestations").flatMap(row =>
      cited(row).map(citekey =>
        DataOracle.text(row, "uid") -> s"attestation:$citekey:${DataOracle.text(row, "targetId")}"
      )
    )
    val queue = rows("queue").map(row =>
      DataOracle.text(row, "uid") -> s"queue:${DataOracle.text(row, "list")}:${DataOracle.text(row, "text")}"
    )
    (plain ++ assets ++ attestations ++ queue).toMap ++ instances

  def listed(bundle: Vector[Byte], names: Map[String, String]): String =
    entries(bundle).map { entry =>
      if entry.path == "manifest.json" then s"== ${entry.path}\n${normal(manifest(entry.text), names)}\n"
      else if entry.path.endsWith(".ndjson") then
        val lines = entry.text.linesIterator.toVector
        lines
          .map(line => normal(DataOracle.json(line), names).linesIterator.mkString(" "))
          .mkString(s"== ${entry.path} (${lines.size.toString} lines)\n", "\n", if lines.isEmpty then "" else "\n")
      else s"== ${entry.path} ${entry.data.size.toString} bytes\n"
    }.mkString

  private def manifest(text: String): Json = DataOracle.json(text) match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.filterNot((key, _) => key == "createdAt" || key == "bundleId").map {
        case ("files", Json.Arr(files)) =>
          "files" -> Json.Arr(files.map {
            case Json.Obj(file) => Json.Obj(JsonObject(file.fields.filterNot(_._1 == "sha256")))
            case other          => other
          })
        case other => other
      }))
    case other => other

  private def measured: Set[String] = Set(
    "bytes",
    "files",
    "durationMs",
    "elapsedMs",
    "tookMillis",
    "ageSeconds",
    "totalBytes",
    "freeBytes",
    "lastBackupAgeSeconds"
  )

  def masked(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map { (key, field) =>
        val digest = key.toLowerCase(Locale.ROOT).matches(".*(rev|hash)(_?(after|before))?")
        key -> (
          if measured(key) && field.asNumber.nonEmpty then Json.fromString("N")
          else if digest && field.asString.nonEmpty then Json.fromString("DIGEST")
          else masked(field)
        )
      }))
    case Json.Arr(values) => Json.Arr(values.map(masked))
    case other            => other

  private def normal(value: Json, names: Map[String, String]): String =
    OracleAnswer(names).of(200, OracleAnswer.laidOut(masked(value))).drop(4)
