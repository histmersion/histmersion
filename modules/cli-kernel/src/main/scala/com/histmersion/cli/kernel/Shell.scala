package com.histmersion
package cli.kernel

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.operation.Command
import api.kernel.problem.Error
import kernel.boundary.cli.NewtypeCli.spelled
import util.console.Console

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import sttp.model.Uri

import scala.annotation.tailrec
import scala.util.control.NonFatal

final class Shell(
    transport: Transport,
    reach: Shell.Reach,
    rendering: Shell.Rendering,
    files: FileAccess = FileAccess.unavailable,
    following: Shell.Following = Shell.Following.none
):
  def run(arguments: Vector[String])(using console: Console): Exit =
    run(Shell.Options.of(arguments))

  def run(options: Shell.Options)(using console: Console): Exit =
    if options.selfCheck == Shell.Asked.Yes then Shell.selfCheck
    else
      options.server.orElse(reach.server) match
        case None =>
          console.problem("name the server: --server <url>, HISTMERSION_SERVER_URL or cli.server-url")
          Exit.Usage
        case Some(written) =>
          Uri.parse(written) match
            case Left(_) =>
              console.problem(s"'$written' is no URL of a server")
              Exit.Usage
            case Right(server) => Session(server, options).run

  final private class Session(server: Uri, options: Shell.Options)(using console: Console):
    private val key = reach.key

    def run: Exit =
      transport.send(
        Transport.Request(method = Command.Method.Get, url = server.addPath("api", "commands"), body = None, key = key)
      ) match
        case Left(unreachable)                                                  => Shell.unreachable(unreachable)
        case Right(answer) if answer.succeeded == Transport.Answer.Kind.Failure => failed(answer)
        case Right(answer)                                                      =>
          Shell.decoded[Command.Listing](answer.body) match
            case None =>
              console.problem("the server's list of commands cannot be read")
              Exit.Fault
            case Some(listing) if options.help == Shell.Asked.Yes || options.rest.isEmpty =>
              listing.commands.foreach(command => console.line(Shell.usage(command)))
              Exit.Done
            case Some(listing) => invoked(listing)

    private def invoked(listing: Command.Listing): Exit =
      Invocation.of(listing, options.rest) match
        case Left(problems) =>
          problems.foreach(problem => console.problem(problem.sentence))
          Exit.Usage
        case Right(invocation) if !confirmed(invocation) =>
          console.problem("the operation was not confirmed")
          Exit.Usage
        case Right(invocation) =>
          FileProjection(
            files,
            new FileProjection.Exchange:
              private val started = transport.now
              def expired: Boolean = transport.expired(started)
              def attempts: Int = transport.attempts
              def send(invocation: Invocation): Either[FileProjection.Failure, Transport.Answer] =
                sent(invocation).left
                  .map(unreachable =>
                    FileProjection.Failure(s"${unreachable.url.toString}: ${unreachable.reason}", Exit.Unreachable)
                  )
                  .flatMap { answer =>
                    if answer.succeeded == Transport.Answer.Kind.Success then Right(answer)
                    else
                      Left(
                        Shell
                          .decoded[Error](answer.body)
                          .fold(
                            FileProjection
                              .Failure(s"the server answered ${answer.status.toString}: ${answer.body}", Exit.Fault)
                          )(error =>
                            FileProjection.Failure(
                              error.problems.toVector.map(_.text.spelled).mkString("; "),
                              Exit.of(error.outcome)
                            )
                          )
                      )
                  }
              def show(invocation: Invocation): Exit = shown(invocation)
              def pause(failures: Int): Unit = transport.pause(failures)
              def render(invocation: Invocation, answer: Transport.Answer): Exit = rendered(invocation, answer)
              def download(invocation: Invocation, path: String): Either[FileProjection.Failure, Unit] =
                var rejection = Option.empty[Transport.Rejected]
                files
                  .binary(path)(sink =>
                    transport
                      .download(Transport.Request(invocation.command.method, invocation.url(server), None, key), sink)
                      .left
                      .map { refused =>
                        rejection = Some(refused)
                        refused.reason
                      }
                  )
                  .left
                  .map(sentence =>
                    rejection.fold(FileProjection.Failure(sentence, Exit.Usage))(refused =>
                      FileProjection.Failure(refused.reason, refused.exit)
                    )
                  )
          ).run(
            invocation,
            listing,
            if options.noWait == Shell.Asked.Yes then JobProjection.Wait.Return else JobProjection.Wait.Follow
          ) match
            case Right(exit)   => exit
            case Left(problem) =>
              console.problem(problem.sentence)
              problem.exit

    private def confirmed(invocation: Invocation): Boolean =
      invocation.command.projection
        .flatMap(_.confirmation)
        .forall(prompt => invocation.query.contains("yes" -> "true") || console.confirm(prompt.spelled))

    private def sent(invocation: Invocation): Either[Transport.Unreachable, Transport.Answer] =
      transport.send(
        Transport.Request(
          method = invocation.command.method,
          url = invocation.url(server),
          body = invocation.body,
          key = key,
          contentType = invocation.command.body match
            case Command.Body.Text   => Some("text/plain")
            case Command.Body.Json   => None
            case Command.Body.Empty  => None
            case Command.Body.Binary => Some("application/octet-stream")
        )
      )

    private def shown(invocation: Invocation): Exit =
      if invocation.command.body == Command.Body.Binary then uploaded(invocation)
      else answered(invocation, sent(invocation))

    private def uploaded(invocation: Invocation): Exit =
      val result = for
        path <- invocation.captures.headOption.orElse(invocation.body).toRight("the command needs its binary file")
        answer <- files.source(path) { source =>
          Right(
            transport.upload(
              Transport.Request(invocation.command.method, invocation.url(server), body = None, key = key),
              source
            )
          )
        }
      yield answer
      result match
        case Left(reason) =>
          console.problem(reason)
          Exit.Usage
        case Right(answer) => answered(invocation, answer)

    private def answered(invocation: Invocation, answer: Either[Transport.Unreachable, Transport.Answer]): Exit =
      answer match
        case Left(unreachable)                                                  => Shell.unreachable(unreachable)
        case Right(answer) if answer.succeeded == Transport.Answer.Kind.Success =>
          val json =
            if options.json == Shell.Asked.Yes || invocation.output == Invocation.Output.Json then Shell.Asked.Yes
            else Shell.Asked.No
          val followed =
            if options.noWait == Shell.Asked.Yes || invocation.following == Invocation.Following.Disabled then None
            else following.followed(invocation, answer.body, asking, json)
          followed.getOrElse(rendered(invocation, answer))
        case Right(answer) => failed(answer, invocation.output)

    private val asking: Shell.Asking = path =>
      transport.send(
        Transport.Request(method = Command.Method.Get, url = server.addPath(path), body = None, key = key)
      )
    private def rendered(invocation: Invocation, answer: Transport.Answer): Exit =
      val rendered =
        if options.json == Shell.Asked.Yes || invocation.output == Invocation.Output.Json then None
        else rendering.markdown(invocation, answer.status, answer.body)
      console.line(rendered.fold(answer.body)(_.spelled))
      invocation.command.projection.flatMap(_.verdict) match
        case None       => Exit.Done
        case Some(path) =>
          Fields
            .decoded(answer.body)
            .toOption
            .flatMap(value => Fields.at(value, path.map(_.spelled)))
            .flatMap(_.asBoolean) match
            case Some(true)  => Exit.Done
            case Some(false) => Exit.Refused
            case None        =>
              console.problem("the server's answer has no declared result verdict")
              Exit.Fault

    private def failed(answer: Transport.Answer, output: Invocation.Output = Invocation.Output.Plain): Exit =
      Shell.decoded[Error](answer.body) match
        case Some(error) =>
          if options.json == Shell.Asked.Yes || output == Invocation.Output.Json then console.line(answer.body)
          else error.problems.toVector.foreach(problem => console.problem(problem.text.spelled))
          Exit.of(error.outcome)
        case None =>
          console.problem(s"the server answered ${answer.status.toString}: ${answer.body}")
          Exit.Fault

object Shell:
  enum Asked derives CanEqual:
    case Yes, No

  final case class Reach(server: Option[String], key: Option[String])

  trait Rendering:
    def markdown(invocation: Invocation, status: Int, body: String): Option[Markdown]

  object Rendering:
    def raw: Rendering = (_, _, _) => None

  trait Asking:
    def get(path: Vector[String]): Either[Transport.Unreachable, Transport.Answer]

  trait Following:
    def followed(invocation: Invocation, body: String, asking: Asking, json: Asked)(using Console): Option[Exit]

  object Following:
    def none: Following = new Following:
      def followed(invocation: Invocation, body: String, asking: Asking, json: Asked)(using Console): Option[Exit] =
        None

  final case class Options(
      server: Option[String],
      json: Asked,
      help: Asked,
      selfCheck: Asked,
      noWait: Asked,
      agent: Agent,
      rest: Vector[String]
  )

  final case class Agent(stated: Vector[(Agent.Part, String)]):
    def orElse(configured: Agent): Agent =
      Agent(stated ++ configured.stated.filterNot(pair => stated.exists(_._1 == pair._1)))

    def requested: Creation.Requested =
      val named = Agent.Part.values.toVector.flatMap(part =>
        stated.reverse.collectFirst { case (`part`, text) if text.trim.nonEmpty => part.field -> Json.fromString(text) }
      )
      Creation.Requested(
        createdBy = Option.when(named.nonEmpty)(readFromString[Creation.By](writeToString(Fields.objectOf(named)))),
        via = Some(Creation.Via.Cli)
      )

  object Agent:
    enum Part derives CanEqual:
      case Plugin, Workflow, Definition, Provider, Model

      def flag: String = this match
        case Plugin     => "--by-plugin"
        case Workflow   => "--by-workflow"
        case Definition => "--by-agent"
        case Provider   => "--by-provider"
        case Model      => "--by-model"

      def field: String = this match
        case Plugin     => "plugin"
        case Workflow   => "workflow"
        case Definition => "agentDefinition"
        case Provider   => "provider"
        case Model      => "model"

      def setting: String = this match
        case Plugin     => "plugin"
        case Workflow   => "workflow"
        case Definition => "definition"
        case Provider   => "provider"
        case Model      => "model"

    def nobody: Agent = Agent(Vector.empty)

  object Options:
    private val noWaiting = "--no-wait"

    def of(arguments: Vector[String]): Options =
      of(arguments.toList, None, json = Asked.No, help = Asked.No, selfCheck = Asked.No, agent = Agent.nobody)

    @tailrec def of(
        arguments: List[String],
        server: Option[String],
        json: Asked,
        help: Asked,
        selfCheck: Asked,
        agent: Agent
    ): Options = arguments match
      case "--server" :: url :: tail =>
        of(tail, Some(url), json = json, help = help, selfCheck = selfCheck, agent = agent)
      case "--json" :: tail => of(tail, server, json = Asked.Yes, help = help, selfCheck = selfCheck, agent = agent)
      case "--help" :: tail => of(tail, server, json = json, help = Asked.Yes, selfCheck = selfCheck, agent = agent)
      case "--self-check" :: tail =>
        of(tail, server, json = json, help = help, selfCheck = Asked.Yes, agent = agent)
      case flag :: value :: tail if Agent.Part.values.exists(_.flag == flag) =>
        val part = Agent.Part.values.filter(_.flag == flag).toVector
        of(
          tail,
          server,
          json = json,
          help = help,
          selfCheck = selfCheck,
          agent = Agent(agent.stated ++ part.map(_ -> value))
        )
      case rest =>
        Options(
          server = server,
          json = json,
          help = help,
          selfCheck = selfCheck,
          noWait = if rest.contains(noWaiting) then Asked.Yes else Asked.No,
          agent = agent,
          rest = rest.toVector.filterNot(_ == noWaiting)
        )

  def usage(command: Command): String =
    val captures =
      command.projection
        .flatMap(projection =>
          projection.argument.map(name =>
            projection.argumentPresence match
              case Command.Parameter.Presence.Required => s"<${name.spelled}>"
              case Command.Parameter.Presence.Optional => s"[<${name.spelled}>]"
          )
        )
        .map(Vector(_))
        .getOrElse(
          command.path.filter(_.role == Command.Segment.Role.Capture).map(segment => s"<${segment.text.spelled}>")
        )
    val parameters = command.parameters.map { parameter =>
      val option = if command.projection.exists(_.switches.contains(parameter.name)) then s"--${parameter.name.spelled}"
      else s"--${parameter.name.spelled} <value>"
      parameter.presence match
        case Command.Parameter.Presence.Required => option
        case Command.Parameter.Presence.Optional => s"[$option]"
    }
    val projected = command.projection.toVector.flatMap { projection =>
      projection.switches
        .filterNot(name => command.parameters.exists(_.name == name))
        .map(name => s"[--${name.spelled}]") ++
        projection.fields.map(field => s"[--${field.option.spelled} <value>]") ++
        projection.assignments.map(field =>
          s"[--${field.option.spelled} <${field.key.spelled}>=<${field.value.spelled}>]"
        ) ++
        projection.baseline.map(name => s"[--${name.spelled} <json>]").toVector ++
        Option.when(projection.baseline.isEmpty)("[--json]").toVector ++
        projection.transfer.map(transfer => s"[--${transfer.output.spelled} <file>]").toVector ++
        projection.transfer.flatMap(_.directory).map(name => s"[--${name.spelled} <directory>]").toVector ++
        projection.files.toVector
          .flatMap(_.relocated)
          .flatMap(section => Vector(s"[--${section.directory.spelled} <directory>]", s"[--${section.skip.spelled}]"))
        ++ projection.confirmation.map(_ => "[--yes]").toVector ++ projection.job
          .map(job => s"[--${job.noWait.spelled}]")
          .toVector
    }
    val body = if command.projection.exists(_.files.isDefined) then Vector.empty
    else
      command.body match
        case Command.Body.Json   => Vector("[--body <json>]")
        case Command.Body.Text   => Vector("[--body <text>]")
        case Command.Body.Empty  => Vector.empty
        case Command.Body.Binary => Vector("[--body <file>]")
    val line = (command.words.map(_.spelled) ++ captures ++ parameters ++ projected ++ body).mkString(" ")
    s"$line\n    ${command.summary.spelled}"

  def selfCheck(using console: Console): Exit =
    val listing = Command.Listing(Vector.empty)
    val readBack = decoded[Command.Listing](writeToString(listing))
    if readBack.map(_.commands.size).contains(listing.commands.size) then
      console.line(s"hello from the capture-checked native CLI: ${Exit.values.size.toString} exit codes, the wire read")
      Exit.Done
    else
      console.problem("the CLI cannot read its own wire records")
      Exit.Fault

  private def unreachable(unreachable: Transport.Unreachable)(using console: Console): Exit =
    console.problem(s"the server at ${unreachable.url.toString} cannot be reached: ${unreachable.reason}")
    Exit.Unreachable

  private def decoded[A](text: String)(using codec: JsonValueCodec[A]): Option[A] =
    try Some(readFromString[A](text))
    catch case NonFatal(_) => None
