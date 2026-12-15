package com.histmersion
package server

import util.database.TestDatabase

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

object MediaOracle:
  final case class Artifact(
      file: String,
      sha256: String,
      bytes: Option[Long],
      sourceSha256: String
  )
  final case class Request(method: String, path: String, headers: Vector[Vector[String]], body: Artifact)
  final case class Response(status: Int, headers: Vector[Vector[String]], body: Artifact)
  final case class Capture(kind: String, database: String, checkpoint: Artifact, request: Request, response: Response)

  def bytes(name: String): Vector[Byte] =
    val stream = Option(getClass.getResourceAsStream(s"/oracle/media/http/$name"))
      .getOrElse(throw IllegalArgumentException(s"no media fixture $name"))
    try stream.readAllBytes().toVector
    finally stream.close()

  def text(name: String): String = String(bytes(name).toArray, UTF_8)

  def captures: Vector[Capture] =
    text("captures.jsonl").linesIterator.map { line =>
      val value = readFromString(line)(using JsonCodec.jsonValueCodec)
      val request = field(value, "request")
      val response = field(value, "response")
      Capture(
        kind = string(field(value, "kind")),
        database = string(field(value, "database")),
        artifact(field(value, "checkpoint")),
        Request(
          method = string(field(request, "method")),
          path = string(field(request, "path")),
          headers(field(request, "headers")),
          artifact(field(request, "body"))
        ),
        Response(
          Math.toIntExact(number(field(response, "status"))),
          headers(field(response, "headers")),
          artifact(field(response, "body"))
        )
      )
    }.toVector

  private def field(value: Json, name: String): Json =
    value.asObject.flatMap(_(name)).getOrElse(throw IllegalArgumentException(s"no media capture field $name"))
  private def string(value: Json): String =
    value.asString.getOrElse(throw IllegalArgumentException("expected capture text"))
  private def number(value: Json): Long = writeToString(value)(using JsonCodec.jsonValueCodec).toLong
  private def headers(value: Json): Vector[Vector[String]] =
    value.asArray
      .getOrElse(throw IllegalArgumentException("expected capture headers"))
      .map { pair =>
        val values = pair.asArray.getOrElse(throw IllegalArgumentException("expected a capture header pair"))
        require(values.size == 2, "expected a capture header pair")
        values.map(string).toVector
      }
      .toVector

  private def artifact(value: Json): Artifact = Artifact(
    file = string(field(value, "file")),
    sha256 = string(field(value, "sha256")),
    bytes = value.asObject.flatMap(_("bytes")).map(number),
    sourceSha256 = string(field(value, "source_sha256"))
  )

  def checked(artifact: Artifact): Vector[Byte] =
    val value = bytes(artifact.file)
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toArray).map(byte => f"${byte & 0xff}%02x").mkString
    require(digest == artifact.sha256, s"media artifact changed: ${artifact.file}")
    require(artifact.bytes.forall(_ == value.size.toLong), s"media artifact length changed: ${artifact.file}")
    value

  def restore(suite: String, artifact: Artifact): Unit =
    val sql = String(checked(artifact).toArray, UTF_8)
    val tables = sql.linesIterator
      .collect {
        case line if line.startsWith("INSERT INTO public.") =>
          line.stripPrefix("INSERT INTO public.").takeWhile(_ != ' ')
      }
      .toVector
      .distinct
      .sorted
    val clear = if tables.isEmpty then ""
    else s"TRUNCATE ${tables.map(table => s"public.$table").mkString(", ")} RESTART IDENTITY CASCADE;"
    TestDatabase.scripted(suite = suite, script = s"SET session_replication_role = replica; $clear\n$sql")

  def read(capture: Capture): Boolean =
    val path = capture.request.path.takeWhile(_ != '?')
    capture.request.method == "GET" && (
      path == "/api/media" || path == "/api/media/facets" || path == "/api/media-geo" ||
        path.startsWith("/api/tiles/media/") ||
        path == "/api/asset-links" || path == "/api/bookmarks" || path.startsWith("/iiif/") ||
        path.matches("/api/media/[^/]+(?:/(?:file|thumb))?") && path != "/api/media/providers" ||
        path.matches("/api/sources/[^/]+/assets(?:/[^/]+/detail)?") || path.matches("/source/[^/]+/assets/[^/]+")
    )
