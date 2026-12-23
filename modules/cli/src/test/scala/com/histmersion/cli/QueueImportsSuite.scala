package com.histmersion
package cli

import cli.kernel.{Exit, Fields, FileAccess, Shell, Transport}
import util.console.Console

import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class QueueImportsSuite extends FunSuite:
  private def reach: Shell.Reach = Shell.Reach(server = Some("http://127.0.0.1:1"), key = None)

  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text

  final private class Server extends Transport:
    val sent: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
      sent += request
      Right(Transport.Answer(200, """{"list":"tasks","items":2,"notes":0,"replaced":3}"""))

  private def files(written: Map[String, String]): FileAccess = new FileAccess:
    def prepare(directory: String): Either[String, Unit] = Left(directory)
    def read(path: String): Either[String, FileAccess.Note] =
      written.get(path).map(text => FileAccess.Note(text, 0L, path, ".")).toRight(s"cannot read: $path")
    def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] = Left(directory)
    def write(directory: String, relative: String, text: String): Either[String, Unit] = Left(directory)

  test("queue import <dir> sends each meta file it finds to its list's import, in the lists' order"):
    val server = Server()
    given Recorded = Recorded()
    val folder = files(Map("work/meta/TASKS.md" -> "# TASKS\n\n- [ ] read\n", "work/LOG.md" -> "# LOG\n"))
    val exit = QueueImports(server, reach, folder).run(Shell.Options.of(Vector("queue", "import", "work")))
    assertEquals(exit, Exit.Done)
    assertEquals(
      server.sent.map(_.url.path.mkString("/")).toVector,
      Vector("api/queue/tasks/import", "api/queue/log/import")
    )
    val text = server.sent.headOption
      .flatMap(_.body)
      .flatMap(body => Fields.decoded(body).toOption)
      .flatMap(json => Fields.at(json, Vector("text")))
      .flatMap(_.asString)
    assertEquals(text, Some("# TASKS\n\n- [ ] read\n"))

  test("a folder without meta files is a usage mistake and sends nothing"):
    val server = Server()
    given Recorded = Recorded()
    val exit = QueueImports(server, reach, files(Map.empty)).run(Shell.Options.of(Vector("queue", "import", "empty")))
    assertEquals(exit, Exit.Usage)
    assert(server.sent.isEmpty)
    assert(QueueImports.selected(Vector("queue", "import", "work")))
    assert(!QueueImports.selected(Vector("queue", "list", "tasks")))
