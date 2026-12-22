package com.histmersion
package server

import hearth.kindlings.jsoniterjson.Json
import munit.Assertions.*

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.zip.GZIPInputStream

import scala.annotation.tailrec

object DataReplay:
  final case class Request(
      index: Int,
      source: String,
      database: String,
      method: String,
      path: String,
      headers: String,
      body: Json,
      response: Json,
      setup: Vector[Json],
      bodyFrom: Option[Int],
      input: Vector[Byte]
  )

  final case class Answer(status: Int, body: Vector[Byte])

  def bytes(name: String): Array[Byte] =
    require(!name.contains('/') && !name.contains('\\'), s"invalid M8 artifact name: $name")
    val stream = Option(getClass.getClassLoader.getResourceAsStream(s"oracle/m8/capture/$name"))
      .getOrElse(fail(s"missing compact M8 input: $name"))
    try stream.readAllBytes()
    finally stream.close()

  def document(name: String): Json = DataOracle.json(String(bytes(name), UTF_8))

  def records(name: String): Vector[Json] = String(bytes(name), UTF_8).linesIterator.map(DataOracle.json).toVector

  def verified(reference: Json): Array[Byte] =
    val name = DataOracle.text(reference, "file")
    val content = bytes(name)
    assertEquals(DataOracle.digest(content), DataOracle.text(reference, "sha256"), name)
    assertEquals(DataOracle.field(reference, "bytes").asNumber.flatMap(_.toInt), Some(content.length), name)
    content

  def scenarios: Vector[Json] = document("scenarios.json").asArray.getOrElse(fail("no M8 scenarios"))

  def scenario(suite: String): Json =
    scenarios.find(entry => DataOracle.text(entry, "suite") == suite).getOrElse(fail(s"unknown M8 scenario: $suite"))

  def requests(suite: String): Vector[Request] =
    records(DataOracle.text(scenario(suite), "requests")).map { record =>
      Request(
        index = DataOracle.field(record, "index").asNumber.flatMap(_.toInt).getOrElse(fail("no request index")),
        source = DataOracle.text(record, "source_capture"),
        database = DataOracle.text(record, "database"),
        method = DataOracle.text(record, "method"),
        path = DataOracle.text(record, "path"),
        headers = DataOracle.text(record, "headers"),
        body = DataOracle.field(record, "body"),
        response = DataOracle.field(record, "response"),
        setup = record.asObject.flatMap(_("setup")).flatMap(_.asArray).getOrElse(Vector.empty),
        bodyFrom = record.asObject.flatMap(_("body_from")).flatMap(_.asNumber).flatMap(_.toInt),
        input = verified(DataOracle.field(record, "body")).toVector
      )
    }

  def expected(request: Request): Answer =
    Answer(
      DataOracle.field(request.response, "status").asNumber.flatMap(_.toInt).getOrElse(fail("no response status")),
      verified(DataOracle.field(request.response, "body")).toVector
    )

  def entries(bundle: Vector[Byte], entry: String): Vector[Json] =
    val input = GZIPInputStream(ByteArrayInputStream(bundle.toArray))
    try
      @tailrec def entries(found: Vector[Json]): Vector[Json] =
        val header = input.readNBytes(512)
        if header.length < 512 || header.forall(_ == 0.toByte) then found
        else
          val name = String(header.take(100).takeWhile(_ != 0.toByte), UTF_8)
          val size = Integer.parseInt(String(header.slice(124, 136).takeWhile(_ != 0.toByte), UTF_8).trim, 8)
          val content = String(input.readNBytes(size), UTF_8)
          val _ = input.readNBytes((512 - size % 512) % 512)
          entries(
            if name == entry then found ++ content.linesIterator.map(DataOracle.json).toVector
            else found
          )
      entries(Vector.empty)
    finally input.close()
