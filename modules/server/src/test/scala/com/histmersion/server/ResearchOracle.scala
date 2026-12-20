package com.histmersion
package server

import util.database.TestDatabase

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.sql.Connection

import scala.io.{Codec, Source}

object ResearchOracle:
  final case class Block(file: String, line: Int, heading: String, body: String) derives CanEqual

  final case class Entry(
      block: Block,
      kind: String,
      owner: String,
      prerequisites: String,
      status: String,
      method: String,
      path: String,
      checkpoint: String
  )

  def creditedByM8(entry: Entry): Boolean =
    entry.owner == "M8" && DataOracle.steps.exists(step =>
      step.answer == s"research/${entry.block.file}.txt" && step.line == entry.block.line &&
        step.heading == entry.block.heading && step.status == "same"
    )

  final case class Capture(
      database: String,
      method: String,
      path: String,
      step: String,
      fixture: String,
      sha256: String,
      body: String
  )

  def files: Vector[String] = Vector("articles", "lint", "exchange", "links")

  def resource(name: String): String =
    val source = Source.fromResource(s"oracle/research/$name")(using Codec.UTF8)
    try source.mkString
    finally source.close()

  def available(name: String): Boolean =
    Option(getClass.getClassLoader.getResource(s"oracle/research/$name")).nonEmpty

  private def section(line: String): Boolean =
    Set(
      "# the rows",
      "# lib, crafted",
      "# home and inc imported lib",
      "# home imported lib",
      "# both went on",
      "# lib, whole",
      "# lib, since the shared history",
      "# the whole bundle imported into an empty collection",
      "# the part since imported into inc",
      "# home's rows",
      "# lib's rows",
      "# home's notes"
    )(line) || line.startsWith("# home merges lib: ")

  def blocks(file: String): Vector[Block] =
    val lines = resource(s"$file.txt").linesIterator.toVector
    val starts = lines.indices.filter { index =>
      val line = lines(index)
      line.startsWith("== ") || section(line) || line.matches("## \\w+ \\d+ rows")
    }.toVector
    starts.zip(starts.drop(1) :+ lines.size).map { (start, end) =>
      Block(file = file, start + 1, heading = lines(start), body = lines.slice(start + 1, end).mkString("\n"))
    }

  def ledger: Vector[Entry] =
    val all = files.flatMap(blocks).map(block => (block.file, block.line) -> block).toMap
    resource("ledger.tsv").linesIterator
      .drop(1)
      .map { line =>
        line.split("\t", -1).toVector match
          case Vector(file, number, heading, kind, owner, prerequisites, status, method, path, checkpoint) =>
            val block = all((file, number.toInt))
            require(block.heading == heading, s"ledger heading moved: $file:$number $heading")
            Entry(
              block,
              kind = kind,
              owner = owner,
              prerequisites = prerequisites,
              status = status,
              method = method,
              path = path,
              checkpoint = checkpoint
            )
          case _ => throw IllegalArgumentException(s"malformed research ledger: $line")
      }
      .toVector

  def captures: Vector[Capture] =
    resource("captures.jsonl").linesIterator.map { line =>
      val json = readFromString(line)(using JsonCodec.jsonValueCodec)
      val fields = json.asObject.getOrElse(throw IllegalArgumentException("capture is not an object"))
      def field(name: String): String =
        fields(name).flatMap(_.asString).getOrElse(throw IllegalArgumentException(s"capture has no $name"))
      Capture(
        database = field("database"),
        method = field("method"),
        path = field("path"),
        step = field("step"),
        fixture = field("fixture"),
        sha256 = field("sha256"),
        body = field("body")
      )
    }.toVector

  def digest(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)).map(byte => f"${byte & 0xff}%02x").mkString

  def scenario(file: String): String = file match
    case "articles" => "art"
    case "lint"     => "lint"
    case "exchange" => "xlib"
    case "links"    => "llib"
    case other      => throw IllegalArgumentException(s"unknown research scenario $other")

  def tables(captures: Vector[Capture]): Vector[String] =
    captures
      .map(_.fixture)
      .distinct
      .flatMap { name =>
        resource(name).linesIterator.collect {
          case line if line.startsWith("INSERT INTO public.") =>
            line.stripPrefix("INSERT INTO public.").takeWhile(_ != ' ')
        }
      }
      .distinct
      .sorted

  def restore(connection: Connection, capture: Capture, tables: Vector[String]): Unit =
    val statement = connection.createStatement()
    try
      val _ = statement.execute("SET session_replication_role = replica")
      if tables.nonEmpty then
        val _ = statement.execute(TestDatabase.emptying(tables))
      val _ = statement.execute(resource(capture.fixture))
    finally statement.close()

  def asked(capture: Capture): String =
    val renamed = Vector(
      "\"name\":\"put_article\"" -> ("\"article\":" -> "\"body\":"),
      "\"name\":\"patch_article\"" -> ("\"patch\":" -> "\"body\":"),
      "\"name\":\"list_articles\"" -> ("\"query\":" -> "\"text\":")
    )
    val argued = renamed
      .collectFirst { case (tool, argument) if capture.path == "/mcp" && capture.body.contains(tool) => argument }
      .fold(capture.body)((master, next) => capture.body.replace(master, next))
    if capture.path == "/mcp" && argued.contains("\"name\":\"check_edits\"") then
      "(\"arguments\":\\{\"slug\":\"[^\"]*\"),".r
        .replaceFirstIn(argued, "$1,\"body\":{")
        .stripSuffix("}}}") + "}}}}"
    else argued

  def toolText(body: String): String =
    val payload = body.linesIterator.find(_.startsWith("data:")).map(_.stripPrefix("data:").trim).getOrElse(body)
    readFromString(payload)(using JsonCodec.jsonValueCodec).asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .getOrElse(throw IllegalArgumentException(s"no MCP text in $body"))

  def captured(entry: Entry, captures: Vector[Capture]): Option[Capture] =
    captures.find { capture =>
      capture.database == scenario(entry.block.file) && capture.step == entry.block.heading.stripPrefix("== ") &&
      capture.method == entry.method
    }
