package com.histmersion
package cli.kernel

import api.kernel.operation.{Asked, Command, Projection}
import kernel.boundary.cli.NewtypeCli.spelled

import sttp.model.Uri

import scala.annotation.tailrec

final case class Invocation(
    command: Command,
    captures: Vector[String],
    query: Vector[(String, String)],
    body: Option[String],
    output: Invocation.Output = Invocation.Output.Plain,
    following: Invocation.Following = Invocation.Following.Default
):
  def asked: Asked = Asked(captures = captures, parameters = query, body = body)

  def url(server: Uri): Uri =
    val sent = query.filterNot(pair =>
      command.projection
        .flatMap(_.transfer)
        .exists(transfer => transfer.output.spelled == pair._1 || transfer.directory.exists(_.spelled == pair._1))
    )
    server.addPath(Invocation.filled(command.path.toList, captures.toList, Vector.empty)).addParams(sent*)

object Invocation:
  enum Following derives CanEqual:
    case Default, Requested, Disabled

  enum Output derives CanEqual:
    case Plain, Json

  enum Problem derives CanEqual:
    case NoCommand(words: Vector[String])
    case UnknownOption(name: String)
    case MissingValue(name: String)
    case MissingArgument(name: String)
    case MissingOption(name: String)
    case ExtraArgument(text: String)
    case NoBody
    case InvalidSwitch(name: String)

    def sentence: String = this match
      case NoCommand(words)      => s"no command '${words.mkString(" ")}': histmersion --help lists them"
      case UnknownOption(name)   => s"the command has no option --$name"
      case MissingValue(name)    => s"--$name needs a value"
      case MissingArgument(name) => s"the command needs its $name"
      case MissingOption(name)   => s"the command needs --$name"
      case ExtraArgument(text)   => s"the command takes no argument '$text'"
      case NoBody                => "the command takes no --body"
      case InvalidSwitch(name)   => s"--$name needs true or false"

  def of(listing: Command.Listing, arguments: Vector[String]): Either[Vector[Problem], Invocation] =
    listing.commands
      .filter(command => arguments.take(command.words.size).sameElements(command.words.map(_.spelled)))
      .maxByOption(_.words.size)
      .toRight(Vector(Problem.NoCommand(arguments.takeWhile(!_.startsWith("--")))))
      .flatMap(command => supplied(command, arguments.drop(command.words.size)))

  private def supplied(command: Command, rest: Vector[String]): Either[Vector[Problem], Invocation] =
    val baseline = command.projection.flatMap(_.baseline).map(_.spelled)
    val sections = command.projection.flatMap(_.files).toVector.flatMap(_.relocated)
    val switches =
      command.projection.toVector.flatMap(_.switches).map(_.spelled).toSet ++ sections.map(_.skip.spelled) ++
        Option.when(baseline.isEmpty)("json") ++
        Option.when(command.projection.exists(_.confirmation.nonEmpty))("yes") ++
        command.projection.flatMap(_.job).map(_.noWait.spelled)
    val read = Read.of(rest.toList, Vector.empty, Vector.empty, Vector.empty, switches)
    val direct = read.options.exists(_._1 == "body") && command.projection.flatMap(_.files).exists {
      case Projection.Files.Import(_, _, _, _, _) => true
      case Projection.Files.Export(_, _, _)       => false
      case Projection.Files.Mirror(_, _)          => false
      case Projection.Files.Seed(_, _, _, _)      => true
    }
    val captureNames = command.projection
      .filterNot(_ => direct)
      .flatMap(_.argument)
      .map(name => Vector(name.spelled))
      .getOrElse(
        command.path.filter(_.role == Command.Segment.Role.Capture).map(_.text.spelled)
      )
    val optionNames = command.parameters.map(_.name.spelled).toSet ++ switches ++
      command.projection.toVector.flatMap(_.fields).map(_.option.spelled) ++ baseline ++
      command.projection.toVector.flatMap(_.assignments).map(_.option.spelled) ++
      command.projection.flatMap(_.transfer).map(_.output.spelled) ++
      command.projection.flatMap(_.transfer).flatMap(_.directory).map(_.spelled) ++
      sections.map(_.directory.spelled) + "body"
    val optionalArgument = !direct && command.projection.exists(projection =>
      projection.argument.nonEmpty && projection.argumentPresence == Command.Parameter.Presence.Optional
    )
    val missingCaptures =
      if optionalArgument then Vector.empty
      else captureNames.drop(read.positional.size).map(Problem.MissingArgument(_))
    val extra = read.positional.drop(captureNames.size).map(Problem.ExtraArgument(_))
    val unknown = read.options.map(_._1).filterNot(optionNames.contains).distinct.map(Problem.UnknownOption(_))
    val missingOptions = command.parameters
      .filter(_.presence == Command.Parameter.Presence.Required)
      .map(_.name.spelled)
      .filterNot(name => read.options.exists(_._1 == name))
      .map(Problem.MissingOption(_))
    val body = read.options.collectFirst { case ("body", text) => text }
    val bodyRefused = body.filter(_ => command.body == Command.Body.Empty).map(_ => Problem.NoBody).toVector
    val invalidSwitches = read.options.collect {
      case (name, value) if switches.contains(name) && value != "true" && value != "false" =>
        Problem.InvalidSwitch(name)
    }
    val problems =
      read.problems ++ missingCaptures ++ extra ++ unknown ++ missingOptions ++ bodyRefused ++ invalidSwitches
    Either.cond(
      problems.isEmpty,
      Invocation(
        command = command,
        captures = read.positional,
        query = read.options.filterNot(pair => pair._1 == "body" || baseline.isEmpty && pair._1 == "json"),
        body = body,
        output = if baseline.isEmpty && read.options.contains("json" -> "true") then Output.Json else Output.Plain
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
        problems: Vector[Problem],
        switches: Set[String]
    ): Read = rest match
      case Nil                                                               => Read(positional, options, problems)
      case option :: tail if option.startsWith("--") && option.contains('=') =>
        val (name, value) = option.drop(2).span(_ != '=')
        of(tail, positional, options :+ (name -> value.drop(1)), problems, switches)
      case option :: tail if option.startsWith("--no-") && switches.contains(option.drop(5)) =>
        of(tail, positional, options :+ (option.drop(5) -> "false"), problems, switches)
      case option :: tail if option.startsWith("--") && switches.contains(option.drop(2)) =>
        of(tail, positional, options :+ (option.drop(2) -> "true"), problems, switches)
      case option :: value :: tail if option.startsWith("--") && !value.startsWith("--") =>
        of(tail, positional, options :+ (option.drop(2) -> value), problems, switches)
      case option :: tail if option.startsWith("--") =>
        of(tail, positional, options, problems :+ Problem.MissingValue(option.drop(2)), switches)
      case argument :: tail => of(tail, positional :+ argument, options, problems, switches)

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
