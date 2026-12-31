package com.histmersion
package server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

import scala.io.{Codec, Source}

object DataOracle:
  val master: String = "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21"

  final case class Answer(name: String, resource: String, sha256: String, lines: Int, existing: Boolean)

  final case class Step(
      id: String,
      answer: String,
      line: Int,
      heading: String,
      kind: String,
      owner: String,
      dependencies: Vector[String],
      sha256: String,
      status: String,
      artifacts: Vector[String]
  )

  def resource(name: String): String =
    val source = Source.fromResource(s"oracle/$name")(using Codec.UTF8)
    try source.mkString
    finally source.close()

  def json(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)

  def field(record: Json, name: String): Json =
    record.asObject.flatMap(_(name)).getOrElse(throw IllegalArgumentException(s"missing M8 field $name"))

  def text(record: Json, name: String): String =
    field(record, name).asString.getOrElse(throw IllegalArgumentException(s"M8 field $name is not text"))

  def array(record: Json, name: String): Vector[Json] =
    field(record, name).asArray.getOrElse(throw IllegalArgumentException(s"M8 field $name is not an array"))

  private def number(record: Json, name: String): Int =
    field(record, name).asNumber.flatMap(_.toInt).getOrElse(throw IllegalArgumentException(s"invalid M8 $name"))

  private def strings(record: Json, name: String): Vector[String] =
    array(record, name).map(_.asString.getOrElse(throw IllegalArgumentException(s"invalid M8 $name element")))

  def manifest: Json = json(resource("m8/answers.json"))

  def answers: Vector[Answer] = array(manifest, "answers").map { entry =>
    Answer(
      name = text(entry, "answer"),
      resource = text(entry, "resource"),
      sha256 = text(entry, "sha256"),
      lines = number(entry, "lines"),
      existing = field(entry, "existing").asBoolean.getOrElse(throw IllegalArgumentException("invalid M8 existing"))
    )
  }

  def steps: Vector[Step] =
    val evidence = json(resource("m8/evidence.json"))
    resource("m8/ledger.jsonl").linesIterator.map { line =>
      val entry = json(line)
      Step(
        id = text(entry, "id"),
        answer = text(entry, "answer"),
        line = number(entry, "line"),
        heading = text(entry, "heading"),
        kind = text(entry, "kind"),
        owner = text(entry, "owner"),
        dependencies = strings(entry, "dependencies"),
        sha256 = text(entry, "sha256"),
        status = text(entry, "status"),
        artifacts = strings(field(evidence, text(entry, "answer")), "hashes")
      )
    }.toVector

  def digest(text: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(text.getBytes(UTF_8))
      .toVector
      .map(byte => f"${byte & 0xff}%02x")
      .mkString

  def digest(bytes: Vector[Byte]): String = ByteFixture.digest(bytes)

  def block(step: Step, following: Option[Step]): String =
    resource(step.answer).linesIterator.toVector
      .slice(step.line - 1, following.fold(Int.MaxValue)(_.line - 1))
      .mkString("", "\n", "\n")

  def replay(step: Step)(actual: => String): Either[String, String] = step.status match
    case "same" if step.artifacts.nonEmpty =>
      val result = actual
      if digest(result) == step.sha256 then Right(result) else Left(s"${step.id}: the replay differs from master")
    case "notYet"  => Left(s"${step.id}: ${step.owner} requires ${step.dependencies.mkString(",")}")
    case "retired" => Left(s"${step.id}: its replay was retired for lasting laws")
    case other     => Left(s"${step.id}: unsupported or unproved M8 status $other")

  def replaySection(answer: String, heading: String, actual: String): Either[String, String] =
    val entries = steps.filter(_.answer == answer)
    val start = entries.indexWhere(_.heading == heading)
    if start < 0 then Left(s"$answer: missing section $heading")
    else
      val selected = if heading.startsWith("=== ") then
        entries.drop(start + 1).takeWhile(!_.heading.startsWith("=== ")).prepended(entries(start))
      else Vector(entries(start))
      val lines = actual.linesIterator.toVector
      val offset = entries(start).line
      val failures = selected.zipWithIndex.flatMap { (step, index) =>
        val end = selected.lift(index + 1).fold(lines.size)(_.line - offset)
        val block = lines.slice(step.line - offset, end).mkString("", "\n", "\n")
        replay(step)(block).left.toOption
      }
      failures.headOption.toLeft(actual)
