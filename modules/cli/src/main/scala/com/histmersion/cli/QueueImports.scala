package com.histmersion

import kernel.boundary.text.Show.shown

package cli {
  import api.automation.worklists.QueueOperations
  import api.kernel.operation.{Answer, Command}
  import cli.kernel.{Exit, Fields, FileAccess, Shell, Transport}
  import util.console.Console

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import hearth.kindlings.jsoniterjson.Json
  import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
  import sttp.model.Uri

  import scala.annotation.tailrec

  final class QueueImports(transport: Transport, reach: Shell.Reach, files: FileAccess):
    def run(options: Shell.Options)(using console: Console): Exit =
      val directory = options.rest.lift(2).getOrElse(".")
      val found = QueueImports.files.flatMap { (list, name) =>
        Vector(s"$directory/$name", s"$directory/meta/$name")
          .map(path => files.read(path))
          .collectFirst { case Right(note) => list -> note.text }
      }
      val result = for
        _ <- Either.cond(
          found.nonEmpty,
          (),
          Transport.Rejected(Exit.Usage, s"$directory holds no ACQUIRE.md, TASKS.md or LOG.md (nor its meta folder)")
        )
        written <- options.server
          .orElse(reach.server)
          .toRight(Transport.Rejected(Exit.Usage, "name the server with --server or cli.server-url"))
        server <- Uri.parse(written).left.map(_ => Transport.Rejected(Exit.Usage, "the server URL cannot be read"))
        imported <- every(server, found.toList, Vector.empty)
      yield imported
      result match
        case Left(problem) =>
          console.problem(problem.reason)
          problem.exit
        case Right(lines) =>
          lines.foreach(console.line)
          Exit.Done

    @tailrec private def every(
        server: Uri,
        pending: List[(String, String)],
        lines: Vector[String]
    ): Either[Transport.Rejected, Vector[String]] =
      pending match
        case Nil                  => Right(lines)
        case (list, text) :: rest =>
          sent(server, list = list, text = text) match
            case Left(problem) => Left(problem)
            case Right(line)   => every(server, rest, lines :+ line)

    private def sent(server: Uri, list: String, text: String): Either[Transport.Rejected, String] =
      transport
        .send(
          Transport.Request(
            method = Command.Method.Post,
            url = server.addPath("api", "queue", list, "import"),
            body = Some(writeToString(Fields.objectOf(Vector("text" -> Json.fromString(text))))),
            key = reach.key
          )
        )
        .left
        .map(unreachable => Transport.Rejected(Exit.Unreachable, unreachable.reason))
        .flatMap(answer =>
          Answer.of(QueueOperations.operation(QueueOperations.ImportQueue), answer.status, answer.body) match
            case Answer.Answered(value) => Right(value.markdown.shown)
            case Answer.Refused(error)  =>
              Left(
                Transport.Rejected(Exit.of(error.outcome), error.problems.toVector.map(_.text.shown).mkString("; "))
              )
            case Answer.Garbled => Left(Transport.Rejected(Exit.Fault, "the server's queue import cannot be read"))
        )

  object QueueImports:
    private def files: Vector[(String, String)] =
      Vector("acquire" -> "ACQUIRE.md", "tasks" -> "TASKS.md", "log" -> "LOG.md")

    def selected(arguments: Vector[String]): Boolean =
      arguments.take(2) == Vector("queue", "import") && arguments.size == 3 && !arguments(2).startsWith("--")
}
