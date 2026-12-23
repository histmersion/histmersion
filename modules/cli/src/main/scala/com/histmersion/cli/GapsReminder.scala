package com.histmersion

import kernel.boundary.cli.NewtypeCli.number
import kernel.boundary.text.Show.shown

package cli {
  import api.kernel.operation.{Answer, Command}
  import api.library.collections.{Collection, CollectionsOperations}
  import cli.kernel.{Exit, Shell, Transport}
  import util.console.Console

  import sttp.model.Uri

  final class GapsReminder(transport: Transport, reach: Shell.Reach):
    def run(options: Shell.Options)(using console: Console): Exit =
      val counted = for
        written <- options.server
          .orElse(reach.server)
          .toRight(
            Transport.Rejected(Exit.Usage, "name the server with --server or cli.server-url")
          )
        server <- Uri.parse(written).left.map(_ => Transport.Rejected(Exit.Usage, "the server URL cannot be read"))
        answer <- transport
          .send(
            Transport.Request(
              method = Command.Method.Get,
              url = server.addPath("api", "acquire", "calibre", "gaps"),
              body = None,
              key = reach.key
            )
          )
          .left
          .map(unreachable => Transport.Rejected(Exit.Unreachable, unreachable.reason))
        listed <- Answer.of(
          CollectionsOperations.operation(CollectionsOperations.CalibreGaps),
          answer.status,
          answer.body
        ) match
          case Answer.Answered(value) => Right(value)
          case Answer.Refused(error)  =>
            Left(Transport.Rejected(Exit.of(error.outcome), error.problems.toVector.map(_.text.shown).mkString("; ")))
          case Answer.Garbled => Left(Transport.Rejected(Exit.Fault, "the server's gaps answer cannot be read"))
      yield listed
      counted match
        case Left(problem) =>
          console.problem(problem.reason)
          problem.exit
        case Right(listed) =>
          GapsReminder.line(listed) match
            case None       => Exit.Done
            case Some(line) =>
              console.line(line)
              Exit.Usage

  object GapsReminder:
    def selected(arguments: Vector[String]): Boolean =
      arguments.contains("--quiet") && (arguments.take(2) == Vector("calibre", "gaps") ||
        arguments.take(2) == Vector("library", "gaps") || arguments.take(3).drop(2) == Vector("gaps"))

    def line(listed: Collection.Export.Listed): Option[String] =
      Option.when(listed.count.number > 0L)(
        s"${listed.count.shown} source(s) with a stored original are not in Calibre: histmersion calibre gaps lists them"
      )
}
