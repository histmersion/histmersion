package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled
import kernel.boundary.text.Show.shown

package cli {
  import api.data.exchange.{Bundle, BundleOperations, MergeMarkdown, MergeOperations}
  import api.kernel.operation.{Answer, Command, Operation}
  import cli.kernel.{Exit, Fields, FileAccess, Invocation, Shell, Transport}
  import util.console.Console

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import hearth.kindlings.optics.syntax.*
  import sttp.model.Uri

  import scala.annotation.tailrec

  final class MergeCommands(transport: Transport, reach: Shell.Reach, files: FileAccess):
    private def failure(exit: Exit, sentence: String): Transport.Rejected = Transport.Rejected(exit, sentence)

    def run(options: Shell.Options)(using console: Console): Exit =
      if options.help == Shell.Asked.Yes then
        console.line(
          "merge plan <bundle file or sha256> [--resolutions file] [--resolve issue=decision] [--editions merge|separate] [--write-template file] [--all] [--json]"
        )
        Exit.Done
      else
        val result = for
          local <- MergeCommands.template(options.rest.toList, Vector.empty, None)
          invocation <- Invocation
            .of(Command.Listing(Vector(MergeOperations.command(MergeOperations.Plan))), local._1)
            .left
            .map(problems => failure(Exit.Usage, problems.map(_.sentence).mkString("; ")))
          prepared <- Fields.projected(invocation, files).left.map(failure(Exit.Usage, _))
          sent = prepared.modify(_.captures).setTo(Vector.empty)
          request <- sent.asked
            .input(MergeOperations.operation(MergeOperations.Plan))
            .toRight(failure(Exit.Usage, "the merge plan request is invalid"))
          server <- options.server
            .orElse(reach.server)
            .toRight(failure(Exit.Usage, "name the server with --server or cli.server-url"))
            .flatMap(value => Uri.parse(value).left.map(_ => failure(Exit.Usage, "the server URL cannot be read")))
          digest <- uploaded(server, request.bundle)
          selected = request.modify(_.bundle).setTo(digest)
          response <- transport
            .send(
              Transport.Request(
                method = Command.Method.Post,
                url = server.addPath("api", "merge", "plan"),
                body = Some(writeToString(selected)),
                key = reach.key
              )
            )
            .left
            .map(value => failure(Exit.Unreachable, value.reason))
          plan <- judged(MergeOperations.operation(MergeOperations.Plan), response)
          _ <- local._2.fold[Either[Transport.Rejected, Unit]](Right(()))(destination =>
            val split = destination.lastIndexOf('/')
            val directory = if split < 0 then "." else if split == 0 then "/" else destination.take(split)
            val relative = destination.drop(split + 1)
            files
              .write(
                directory = directory,
                relative = relative,
                text = plan.template.shown
              )
              .left
              .map(failure(Exit.Usage, _))
          )
        yield
          console.line(if options.json == Shell.Asked.Yes || invocation.output == Invocation.Output.Json then
            writeToString(plan)
          else MergeMarkdown.plan(plan).shown)
          if plan.ok == Bundle.Ok.passed then Exit.Done else Exit.Conflict
        result.fold(problem => { console.problem(problem.reason); problem.exit }, identity)

    private def judged[I, O](
        operation: Operation[I, O],
        response: Transport.Answer
    ): Either[Transport.Rejected, O] =
      Answer.of(operation, response.status, response.body) match
        case Answer.Answered(value) => Right(value)
        case Answer.Refused(error)  =>
          Left(failure(Exit.of(error.outcome), error.problems.toVector.map(_.text.shown).mkString("; ")))
        case Answer.Garbled => Left(failure(Exit.Fault, "the server's merge response cannot be read"))

    private def uploaded(server: Uri, bundle: Bundle.Digest): Either[Transport.Rejected, Bundle.Digest] =
      val path = bundle.spelled
      if path.matches("[a-f0-9]{64}") then Right(bundle)
      else
        var rejection = Option.empty[Transport.Rejected]
        files
          .source(path) { source =>
            transport
              .upload(
                Transport.Request(
                  method = Command.Method.Post,
                  url = server.addPath("api", "bundle", "upload"),
                  body = None,
                  key = reach.key
                ),
                source
              )
              .left
              .map(value => failure(Exit.Unreachable, value.reason))
              .flatMap(response => judged(BundleOperations.operation(BundleOperations.Upload), response))
              .flatMap(upload =>
                Either.cond(
                  upload.problems.isEmpty,
                  upload.sha256,
                  failure(Exit.Usage, upload.problems.map(_.text.shown).mkString("; "))
                )
              )
              .left
              .map { problem => rejection = Some(problem); problem.reason }
          }
          .left
          .map(sentence => rejection.getOrElse(failure(Exit.Usage, sentence)))

  object MergeCommands:
    def selected(arguments: Vector[String]): Boolean = arguments.take(2) == Vector("merge", "plan")

    @tailrec private def template(
        arguments: List[String],
        kept: Vector[String],
        destination: Option[String]
    ): Either[Transport.Rejected, (Vector[String], Option[String])] = arguments match
      case "--write-template" :: path :: rest if destination.isEmpty => template(rest, kept, Some(path))
      case "--write-template" :: _                                   =>
        Left(Transport.Rejected(Exit.Usage, "give --write-template once with a destination"))
      case head :: rest => template(rest, kept :+ head, destination)
      case Nil          => Right(kept -> destination)
}
