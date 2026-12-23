package com.histmersion
package cli

import api.kernel.operation.{Catalogue, Command}
import api.library.query.QueryOperations
import cli.kernel.{Exit, Fields, FileAccess, Shell, Transport}
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class QueryCommandSuite extends FunSuite:
  private def reach: Shell.Reach = Shell.Reach(server = Some("http://127.0.0.1:1"), key = None)
  private def listing: String = writeToString(Command.Listing(QueryOperations.operations.map {
    case Catalogue.Declared(declared) => QueryOperations.command(declared)
  }))

  private given Console = new Console:
    def line(text: String): Unit =
      val _ = text
    def problem(text: String): Unit =
      val _ = text

  private def transport(requests: ArrayBuffer[Transport.Request]): Transport = new Transport:
    def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
      requests += request
      val body = request.url.path.lastOption match
        case Some("commands") => listing
        case _                => """{"columns":[],"rows":[]}"""
      Right(Transport.Answer(200, body))

  private def files(written: Map[String, String]): FileAccess = new FileAccess:
    def prepare(directory: String): Either[String, Unit] = Left(directory)
    def read(path: String): Either[String, FileAccess.Note] =
      written.get(path).map(text => FileAccess.Note(text, 0L, path, ".")).toRight(s"cannot read: $path")
    def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] = Left(directory)
    def write(directory: String, relative: String, text: String): Either[String, Unit] = Left(directory)

  private def sentSql(requests: ArrayBuffer[Transport.Request]): Option[String] =
    requests.lastOption
      .flatMap(_.body)
      .flatMap(text => Fields.decoded(text).toOption)
      .flatMap(json => Fields.at(json, Vector("sql")))
      .flatMap(_.asString)

  private val statement = """SELECT citekey FROM sources WHERE title LIKE 'A "walled" city\%' """

  test("the statement given as the plain argument travels unescaped as the body's sql"):
    val requests = ArrayBuffer.empty[Transport.Request]
    assertEquals(Shell(transport(requests), reach, Shell.Rendering.raw).run(Vector("query", statement)), Exit.Done)
    assertEquals(requests.last.url.toString, "http://127.0.0.1:1/api/query")
    assertEquals(sentSql(requests), Some(statement))

  test("--file reads the statement from a file, as the argument would carry it"):
    val requests = ArrayBuffer.empty[Transport.Request]
    val shell = Shell(transport(requests), reach, Shell.Rendering.raw, files(Map("walls.sql" -> statement)))
    assertEquals(shell.run(Vector("query", "--file", "walls.sql")), Exit.Done)
    assertEquals(sentSql(requests), Some(statement))

  test("the JSON body still works, and an unreadable file is refused before anything is sent"):
    val requests = ArrayBuffer.empty[Transport.Request]
    val shell = Shell(transport(requests), reach, Shell.Rendering.raw, files(Map.empty))
    assertEquals(shell.run(Vector("query", "--body", """{"sql":"SELECT 1"}""")), Exit.Done)
    assertEquals(sentSql(requests), Some("SELECT 1"))
    requests.clear()
    assertNotEquals(shell.run(Vector("query", "--file", "missing.sql")), Exit.Done)
    assert(requests.forall(_.url.path.lastOption.contains("commands")), requests.toString)
