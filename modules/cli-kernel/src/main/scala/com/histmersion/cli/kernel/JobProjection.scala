package com.histmersion
package cli.kernel

import api.kernel.operation.{Command, Projection}
import kernel.boundary.cli.NewtypeCli.spelled

import hearth.kindlings.jsoniterjson.Json

final class JobProjection(exchange: TransferProjection.Exchange):
  def run(
      invocation: Invocation,
      listing: Command.Listing,
      job: Projection.Job,
      waiting: JobProjection.Wait
  ): Either[FileProjection.Failure, Exit] =
    for
      command <- listing.commands
        .find(_.words == job.command)
        .filter(_.method == Command.Method.Get)
        .toRight(FileProjection.Failure("the server's job status command is missing", Exit.Fault))
      first <- exchange.send(invocation)
      json <- decoded(first)
      id <- text(json, job.id)
      completed <- waiting match
        case JobProjection.Wait.Return => Right(first)
        case JobProjection.Wait.Follow => finished(invocation, command, job, id, first, json)
    yield exchange.render(invocation, completed)

  private def finished(
      invocation: Invocation,
      command: Command,
      job: Projection.Job,
      id: String,
      first: Transport.Answer,
      initial: Json
  ): Either[FileProjection.Failure, Transport.Answer] =
    var answer = first
    var json = initial
    var result: Either[FileProjection.Failure, Transport.Answer] = Right(first)
    var pending = true
    var failures = 0
    while pending && result.isRight do
      (text(json, job.id), text(json, job.state)) match
        case (Left(problem), _)                          => result = Left(problem)
        case (_, Left(problem))                          => result = Left(problem)
        case (Right(current), Right(_)) if current != id =>
          result = Left(FileProjection.Failure("the job changed while following it", Exit.Conflict))
        case (Right(_), Right(state)) if state == job.done.spelled =>
          result = Right(answer)
          pending = false
        case (Right(_), Right(state)) if job.pending.exists(_.spelled == state) =>
          if exchange.expired then
            result = Left(
              FileProjection.Failure(
                s"job $id is still working; inspect it with ${job.command.map(_.spelled).mkString(" ")} $id",
                Exit.Unknown
              )
            )
          else
            exchange.pause(failures)
            val next = exchange
              .send(Invocation(command, Vector(id), Vector.empty, None, invocation.output))
              .flatMap(answer => decoded(answer).map(json => (answer, json)))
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
        case (Right(_), Right(state)) =>
          val problems = Fields
            .at(json, job.problems.map(_.spelled))
            .flatMap(_.asArray)
            .toVector
            .flatten
            .flatMap(problem => Fields.at(problem, Vector("text")).flatMap(_.asString))
          result = Left(
            FileProjection.Failure(
              if problems.isEmpty then s"job $id ended as $state" else problems.mkString("; "),
              Exit.Unavailable
            )
          )
    result

  private def decoded(answer: Transport.Answer): Either[FileProjection.Failure, Json] =
    Fields.decoded(answer.body).left.map(sentence => FileProjection.Failure(sentence, Exit.Fault))

  private def text(json: Json, path: Vector[Command.Parameter.Name]): Either[FileProjection.Failure, String] =
    Fields
      .at(json, path.map(_.spelled))
      .flatMap(_.asString)
      .toRight(FileProjection.Failure("the server's job status cannot be read", Exit.Fault))

object JobProjection:
  enum Wait derives CanEqual:
    case Follow, Return
