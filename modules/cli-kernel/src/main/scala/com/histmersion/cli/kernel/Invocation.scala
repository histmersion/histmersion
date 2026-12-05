package com.histmersion.cli.kernel

import com.histmersion.api.kernel.operation.{Asked, Command}
import com.histmersion.kernel.boundary.cli.NewtypeCli.spelled
import scala.annotation.tailrec
import sttp.model.Uri

final case class Invocation(
    command: Command,
    captures: Vector[String],
    query: Vector[(String, String)],
    body: Option[String]
):
  def asked: Asked = Asked(captures = captures, parameters = query, body = body)

  def url(server: Uri): Uri =
    server.addPath(Invocation.filled(command.path.toList, captures.toList, Vector.empty)).addParams(query*)

object Invocation:
  enum Problem derives CanEqual:
    case NoCommand(words: Vector[String])
    case UnknownOption(name: String)
    case MissingValue(name: String)
    case MissingArgument(name: String)
    case MissingOption(name: String)
    case ExtraArgument(text: String)
    case NoBody

    def sentence: String = this match
      case NoCommand(words)      => s"no command '${words.mkString(" ")}': histmersion --help lists them"
      case UnknownOption(name)   => s"the command has no option --$name"
      case MissingValue(name)    => s"--$name needs a value"
      case MissingArgument(name) => s"the command needs its $name"
      case MissingOption(name)   => s"the command needs --$name"
      case ExtraArgument(text)   => s"the command takes no argument '$text'"
      case NoBody                => "the command takes no --body"

  def of(listing: Command.Listing, arguments: Vector[String]): Either[Vector[Problem], Invocation] =
    listing.commands
      .filter(command => arguments.take(command.words.size).sameElements(command.words.map(_.spelled)))
      .maxByOption(_.words.size)
      .toRight(Vector(Problem.NoCommand(arguments.takeWhile(!_.startsWith("--")))))
      .flatMap(command => supplied(command, arguments.drop(command.words.size)))

  private def supplied(command: Command, rest: Vector[String]): Either[Vector[Problem], Invocation] =
    val read = Read.of(rest.toList, Vector.empty, Vector.empty, Vector.empty)
    val captureNames = command.path.filter(_.role == Command.Segment.Role.Capture).map(_.text.spelled)
    val optionNames = command.parameters.map(_.name.spelled).toSet + "body"
    val missingCaptures = captureNames.drop(read.positional.size).map(Problem.MissingArgument(_))
    val extra = read.positional.drop(captureNames.size).map(Problem.ExtraArgument(_))
    val unknown = read.options.map(_._1).filterNot(optionNames.contains).distinct.map(Problem.UnknownOption(_))
    val missingOptions = command.parameters
      .filter(_.presence == Command.Parameter.Presence.Required)
      .map(_.name.spelled)
      .filterNot(name => read.options.exists(_._1 == name))
      .map(Problem.MissingOption(_))
    val body = read.options.collectFirst { case ("body", text) => text }
    val bodyRefused = body.filter(_ => command.body == Command.Body.Empty).map(_ => Problem.NoBody).toVector
    val problems = read.problems ++ missingCaptures ++ extra ++ unknown ++ missingOptions ++ bodyRefused
    Either.cond(
      problems.isEmpty,
      Invocation(
        command = command,
        captures = read.positional,
        query = read.options.filterNot(_._1 == "body"),
        body = body
      ),
      problems
    )

  final private case class Read(
      positional: Vector[String],
      options: Vector[(String, String)],
      problems: Vector[Problem]
  )

  private object Read:
    @tailrec def of(
        rest: List[String],
        positional: Vector[String],
        options: Vector[(String, String)],
        problems: Vector[Problem]
    ): Read = rest match
      case Nil                                                               => Read(positional, options, problems)
      case option :: tail if option.startsWith("--") && option.contains('=') =>
        val (name, value) = option.drop(2).span(_ != '=')
        of(tail, positional, options :+ (name -> value.drop(1)), problems)
      case option :: value :: tail if option.startsWith("--") && !value.startsWith("--") =>
        of(tail, positional, options :+ (option.drop(2) -> value), problems)
      case option :: tail if option.startsWith("--") =>
        of(tail, positional, options, problems :+ Problem.MissingValue(option.drop(2)))
      case argument :: tail => of(tail, positional :+ argument, options, problems)

  @tailrec private def filled(
      segments: List[Command.Segment],
      captures: List[String],
      done: Vector[String]
  ): Vector[String] =
    segments match
      case Nil                                                           => done
      case segment :: tail if segment.role == Command.Segment.Role.Fixed =>
        filled(tail, captures, done :+ segment.text.spelled)
      case _ :: tail =>
        captures match
          case value :: more => filled(tail, more, done :+ value)
          case Nil           => filled(tail, Nil, done)
