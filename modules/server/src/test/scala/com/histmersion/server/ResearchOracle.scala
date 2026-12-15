package com.histmersion
package server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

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

  def captured(entry: Entry, captures: Vector[Capture]): Option[Capture] =
    captures.find { capture =>
      capture.database == scenario(entry.block.file) && capture.step == entry.block.heading.stripPrefix("== ") &&
      capture.method == entry.method
    }
