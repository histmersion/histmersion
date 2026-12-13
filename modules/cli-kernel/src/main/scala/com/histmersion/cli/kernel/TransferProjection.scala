package com.histmersion
package cli.kernel

import api.kernel.operation.{Command, Projection}
import kernel.boundary.cli.NewtypeCli.spelled

import hearth.kindlings.jsoniterjson.Json

final class TransferProjection(exchange: TransferProjection.Exchange):
  def run(
      invocation: Invocation,
      listing: Command.Listing,
      transfer: Projection.Transfer
  ): Either[FileProjection.Failure, Exit] =
    val output = invocation.query.collectFirst { case (name, value) if name == transfer.output.spelled => value }
    val directory = invocation.query.collectFirst {
      case (name, value) if transfer.directory.exists(_.spelled == name) => value
    }
    val request = invocation
    transfer.follow match
      case None =>
        output
          .toRight(FileProjection.Failure(s"give --${transfer.output.spelled} <file>", Exit.Usage))
          .flatMap(path => exchange.download(request, path))
          .map(_ => Exit.Done)
      case Some(follow) =>
        for
          _ <- Either.cond(
            output.isEmpty || directory.isEmpty,
            (),
            FileProjection.Failure("give one local download destination", Exit.Usage)
          )
          status <- command(listing, follow.command)
          answer <- exchange.send(request)
          first <- decoded(answer)
          file <- text(first, transfer.file)
          _ <- Either.cond(
            file.nonEmpty && !file.contains('/') && !file.contains('\\') && file != "." && file != "..",
            (),
            FileProjection.Failure("the server's download filename is unsafe", Exit.Fault)
          )
          completed <- finished(request, status, answer, first, file, transfer, follow)
          _ <- output.orElse(directory.map(parent => s"$parent/$file")) match
            case None       => Right(())
            case Some(path) =>
              command(listing, transfer.download).flatMap(download =>
                exchange.download(Invocation(download, Vector(file), Vector.empty, None), path)
              )
        yield exchange.render(request, completed)

  private def finished(
      request: Invocation,
      status: Command,
      initial: Transport.Answer,
      initialJson: Json,
      file: String,
      transfer: Projection.Transfer,
      follow: Projection.Follow
  ): Either[FileProjection.Failure, Transport.Answer] =
    var answer = initial
    var json = initialJson
    var result: Either[FileProjection.Failure, Transport.Answer] = Right(initial)
    var pending = true
    var failures = 0
    while pending && result.isRight do
      (text(json, follow.state), text(json, transfer.file)) match
        case (Left(problem), _)                            => result = Left(problem)
        case (_, Left(problem))                            => result = Left(problem)
        case (Right(_), Right(current)) if current != file =>
          result = Left(FileProjection.Failure("the active job changed while following it", Exit.Conflict))
        case (Right(state), Right(_)) if state == follow.done.spelled =>
          result = Right(answer)
          pending = false
        case (Right(state), Right(_)) if state == follow.running.spelled =>
          if exchange.expired then
            result = Left(
              FileProjection
                .Failure("work is still running; check " + follow.command.map(_.spelled).mkString(" "), Exit.Unknown)
            )
          else
            exchange.pause(failures)
            val next = for
              response <- exchange.send(Invocation(status, Vector.empty, Vector.empty, None, request.output))
              decoded <- decoded(response)
            yield (response, decoded)
            next match
              case Left(problem)
                  if Set(Exit.Unreachable, Exit.Unavailable, Exit.Unknown).contains(
                    problem.exit
                  ) && failures < exchange.attempts - 1 =>
                failures += 1
              case Left(problem)              => result = Left(problem)
              case Right((response, decoded)) =>
                answer = response
                json = decoded
                failures = 0
        case (Right(_), Right(_)) =>
          val problems = Fields
            .at(json, follow.problems.map(_.spelled))
            .flatMap(_.asArray)
            .toVector
            .flatten
            .flatMap(problem => Fields.at(problem, Vector("text")).flatMap(_.asString))
          result = Left(
            FileProjection.Failure(
              problems.mkString("; ") match
                case ""      => "the background job failed"
                case message => message
              ,
              Exit.Unavailable
            )
          )
    result

  private def command(listing: Command.Listing, words: Vector[Command.Word]): Either[FileProjection.Failure, Command] =
    listing.commands
      .find(_.words == words)
      .toRight(FileProjection.Failure("the server's workflow command is missing", Exit.Fault))

  private def decoded(answer: Transport.Answer): Either[FileProjection.Failure, Json] =
    Fields.decoded(answer.body).left.map(sentence => FileProjection.Failure(sentence, Exit.Fault))

  private def text(json: Json, path: Vector[Command.Parameter.Name]): Either[FileProjection.Failure, String] =
    Fields
      .at(json, path.map(_.spelled))
      .flatMap(_.asString)
      .toRight(FileProjection.Failure("the server's workflow status cannot be read", Exit.Fault))

object TransferProjection:
  trait Exchange:
    def pause(failures: Int): Unit
    def expired: Boolean
    def attempts: Int
    def send(invocation: Invocation): Either[FileProjection.Failure, Transport.Answer]
    def download(invocation: Invocation, path: String): Either[FileProjection.Failure, Unit]
    def render(invocation: Invocation, answer: Transport.Answer): Exit
