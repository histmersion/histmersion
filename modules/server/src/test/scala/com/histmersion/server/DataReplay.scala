package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.{Database, Instance, TestDatabase}

import hearth.kindlings.jsoniterjson.Json
import munit.Assertions.*

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8

import scala.io.{Codec, Source}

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

  def checkedTarget(url: String): Unit =
    val target = URI.create(url.stripPrefix("jdbc:"))
    require(
      target.getScheme == "postgresql" && target.getHost == "127.0.0.1" && target.getPort == 55473 &&
        Option(target.getPath).exists(path => path.endsWith("_test") && !path.drop(1).contains('/')) &&
        Option(target.getQuery).isEmpty && Option(target.getFragment).isEmpty && Option(target.getUserInfo).isEmpty,
      "M8 replay requires 127.0.0.1:55473 and a *_test database without options or credentials"
    )

  private def checkConfiguredTarget(): Unit =
    val source = Source.fromResource("histmersion/test-database.tsv")(using Codec.UTF8)
    try
      val url = source.getLines().find(_.startsWith("url\t")).getOrElse(fail("no M8 test database"))
      checkedTarget(url.stripPrefix("url\t"))
    finally source.close()

  def rebuild[A](suite: String, through: Int)(prepare: (Database, Json) => Unit)(
      execute: (Map[String, Database], Vector[Request]) => A
  ): A =
    checkConfiguredTarget()
    val all = requests(suite)
    require(through >= 0 && through < all.size, "M8 replay step is outside its scenario")
    val prefix = all.take(through + 1)
    val names = prefix.map(_.database).distinct
    val base = document(DataOracle.text(scenario(suite), "base"))
    def opened(remaining: Vector[String], databases: Map[String, Database]): A = remaining.headOption match
      case None       => execute(databases, prefix)
      case Some(name) =>
        require(name.endsWith("_test"))
        TestDatabase.scratch(s"m8_replay_${names.indexOf(name)}") { settings =>
          checkedTarget(settings.url.shown)
          TestDatabase.opened(settings, Instance.Holder("m8-replay")) { database =>
            val _ = database.migrate().getOrElse(fail("next's migration chain did not apply"))
            prepare(database, DataOracle.field(base, name))
            opened(remaining.tail, databases.updated(name, database))
          }
        }
    opened(names, Map.empty)

  def inputFor(request: Request, answers: Vector[Answer]): Vector[Byte] =
    request.bodyFrom.fold(request.input) { index =>
      require(
        index >= 0 && index < request.index && index < answers.size,
        "a replay input must come from an earlier next response"
      )
      answers(index).body
    }

  def replay(suite: String, through: Int)(prepare: (Database, Json) => Unit)(
      setup: (Map[String, Database], Json) => Unit
  )(
      send: (Map[String, Database], Request) => Answer
  )(compare: (Request, Answer, Answer) => Unit): Vector[Answer] =
    rebuild(suite, through)(prepare) { (databases, prefix) =>
      prefix.foldLeft(Vector.empty[Answer]) { (answers, request) =>
        request.setup.foreach(action => setup(databases, action))
        val actual = send(databases, request.copy(input = inputFor(request, answers)))
        compare(request, actual, expected(request))
        answers :+ actual
      }
    }
