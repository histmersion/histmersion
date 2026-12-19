package com.histmersion.operations.registry

import chimp.server.{
  McpServer,
  NoStructuredOutput,
  OriginCheck,
  SecuredServerContext,
  ServerTool,
  Tool as Declared,
  ToolResult,
  ToolSchema
}
import chimp.server.transport.SecuredServerHttpTransport
import com.histmersion.api.kernel.operation.Operation
import com.histmersion.api.kernel.problem.Error
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.operations.grant.Authorizer
import io.circe.{Decoder, DecodingFailure, Json}
import io.circe.parser.parse
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability
import scala.math.max
import sttp.model.{HeaderNames, StatusCode}
import sttp.shared.Identity
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.decodefailure.DecodeFailureHandler
import sttp.tapir.{
  emptyInput,
  extractFromRequest,
  paths,
  statusCode,
  stringBody,
  stringJsonBody,
  stringToPath,
  EndpointInput
}

final class Mcp(
    authentication: Authentication,
    authorizer: Authorizer,
    answers: Answers,
    inProcess: InProcess,
    decodeFailures: DecodeFailureHandler[Identity],
    limits: () => Mcp.Limits
):
  def endpoint(tools: Vector[Tool], about: Mcp.About): ServerEndpoint[Any, Identity] =
    Operation.answering.post
      .in(about.path.foldLeft[EndpointInput[Unit]](emptyInput)((path, segment) => path / segment))
      .in(stringBody)
      .securityIn(extractFromRequest(request => request))
      .out(statusCode)
      .out(stringJsonBody)
      .handleSecurity(request =>
        authentication.principal(request).map(principal => Mcp.Caller(request, principal)).left.map(answers.error)
      )
      .handle((caller: Mcp.Caller) =>
        (message: String) =>
          val reply =
            InProcess(Vector(offered(Mcp.permitted(tools, authorizer, caller.principal), about)), decodeFailures)
              .answer(caller.request, Some(message))
          reply.body
            .map(text => (reply.status, text))
            .toRight(answers.error(NonEmptyVector.one(Mcp.Problem.Unanswered)))
      )

  def gated(gate: Mcp.Gate, about: Mcp.About): ServerEndpoint[Any, Identity] =
    Operation.answering.post
      .in(about.path.foldLeft[EndpointInput[Unit]](emptyInput)((path, segment) => path / segment))
      .in(paths)
      .in(stringBody)
      .securityIn(extractFromRequest(request => request))
      .out(statusCode)
      .out(stringJsonBody)
      .handleSecurity(request => authentication.reached(request).map(_ => request).left.map(answers.error))
      .handle((request: ServerRequest) =>
        (sent: (List[String], String)) =>
          val (below, message) = sent
          val asked = Mcp.Gate.Asked(
            authorization = request.header(HeaderNames.Authorization).map(Mcp.Gate.Authorization.of),
            below = below.toVector.map(Mcp.Gate.Segment.of)
          )
          gate
            .listed(asked)
            .left
            .map(answers.error)
            .flatMap { tools =>
              val reply = InProcess(Vector(admitted(gate, asked, tools, about, below)), decodeFailures)
                .answer(request, Some(message))
              reply.body
                .map(text => (reply.status, text))
                .toRight(answers.error(NonEmptyVector.one(Mcp.Problem.Unanswered)))
            }
      )

  private def admitted(
      gate: Mcp.Gate,
      asked: Mcp.Gate.Asked,
      tools: Vector[Mcp.Gate.Offered],
      about: Mcp.About,
      below: List[String]
  ): ServerEndpoint[Any, Identity] =
    val path = about.path.toList ++ below
    val server = McpServer[Identity](name = about.name, version = about.version, originCheck = OriginCheck.disabled)
      .serverSecurityLogicPure[ServerRequest, (StatusCode, Error), ServerRequest](
        extractFromRequest(request => request),
        statusCode.and(Operation.json[Error])
      )(request => Right(request))
      .addTools(tools.map(tool => lent(gate, asked, tool))*)
    SecuredServerHttpTransport[Identity, ServerRequest, (StatusCode, Error), ServerRequest](path)
      .serve(server)

  private def lent(
      gate: Mcp.Gate,
      asked: Mcp.Gate.Asked,
      tool: Mcp.Gate.Offered
  ): ServerTool[Json, NoStructuredOutput, Identity, SecuredServerContext[Identity, ServerRequest]] =
    Declared[Json, NoStructuredOutput](
      name = tool.name.shown,
      description = Some(tool.description.shown),
      inputSchema = ToolSchema.Raw(parse(tool.input.shown).getOrElse(Json.obj())),
      inputDecoder = Mcp.bounded(limits),
      outputSchema = None,
      annotations = None
    ).handleSecured[ServerRequest] { (arguments, _) =>
      val most = limits().result
      gate.called(asked, tool.name, Mcp.Gate.Arguments.of(arguments.noSpaces)) match
        case Right(reply)   => ToolResult.text(most.cut(reply.shown))
        case Left(problems) =>
          ToolResult.error(most.cut(answers.error(problems)._2.problems.toVector.map(_.text.shown).mkString("\n")))
    }

  private def offered(tools: Vector[Tool], about: Mcp.About): ServerEndpoint[Any, Identity] =
    val server = McpServer[Identity](name = about.name, version = about.version, originCheck = OriginCheck.disabled)
      .serverSecurityLogicPure[ServerRequest, (StatusCode, Error), ServerRequest](
        extractFromRequest(request => request),
        statusCode.and(Operation.json[Error])
      )(request => Right(request))
      .addTools(tools.map(served)*)
    SecuredServerHttpTransport[Identity, ServerRequest, (StatusCode, Error), ServerRequest](about.path.toList)
      .serve(server)

  private def served(
      tool: Tool
  ): ServerTool[Json, NoStructuredOutput, Identity, SecuredServerContext[Identity, ServerRequest]] =
    Declared[Json, NoStructuredOutput](
      name = tool.name.shown,
      description = Some(tool.description),
      inputSchema = ToolSchema.Raw(tool.input),
      inputDecoder = Mcp.bounded(limits),
      outputSchema = None,
      annotations = None
    ).handleSecured[ServerRequest] { (arguments, request) =>
      val result = tool.request(request, arguments) match
        case Left(refused)    => refused
        case Right(forwarded) => tool.answer(forwarded, inProcess.answer(forwarded.request, forwarded.body))
      val most = limits().result
      result match
        case Tool.Result.Answered(text) => ToolResult.text(most.cut(text))
        case Tool.Result.Refused(text)  => ToolResult.error(most.cut(text))
    }

object Mcp:
  final case class About(name: String, version: String, path: Vector[String])

  final case class Limits(result: ResultMaxChars, arguments: ArgumentsMaxChars)

  type ResultMaxChars = ResultMaxChars.T
  object ResultMaxChars extends Newtype[Int, Pure]:
    extension (most: ResultMaxChars)
      def cut(text: String): String =
        val limit = unwrap(most)
        if limit <= 0 || text.length <= limit then text
        else
          val room = max(1, limit - trailerRoom - readOn.length)
          val line = text.lastIndexOf('\n', room)
          val at = if line >= room / 2 then line else room
          s"${text.substring(0, at).stripTrailing}\n\n_…cut at ${at.toString} of ${text.length.toString} characters — ${readOn}_"

    private def trailerRoom: Int = 160

    private def readOn: String =
      "ask for less: the tool's own paging (offset, chars, limit, before) or a narrower filter"

  type ArgumentsMaxChars = ArgumentsMaxChars.T
  object ArgumentsMaxChars extends Newtype[Int, Pure]:
    extension (most: ArgumentsMaxChars)
      def refusal(arguments: Json): Option[String] =
        val limit = unwrap(most)
        val chars = arguments.noSpaces.length
        Option.when(limit > 0 && chars > limit)(
          s"the arguments hold ${chars.toString} characters, more than the server takes"
        )

  private def bounded(limits: () => Limits): Decoder[Json] = Decoder.instance { cursor =>
    limits().arguments
      .refusal(cursor.value)
      .fold(Right(cursor.value))(refusal => Left(DecodingFailure(refusal, cursor.history)))
  }

  final private case class Caller(request: ServerRequest, principal: Principal)

  trait Gate extends SharedCapability:
    def listed(asked: Gate.Asked): Either[Problems, Vector[Gate.Offered]]
    def called(asked: Gate.Asked, name: Gate.Name, arguments: Gate.Arguments): Either[Problems, Gate.Reply]

  object Gate:
    final case class Asked(authorization: Option[Authorization], below: Vector[Segment])
    final case class Offered(name: Name, description: Description, input: ToolInput)

    type Authorization = Authorization.T
    object Authorization extends Newtype[String, Pure]:
      private[registry] def of(header: String): Authorization = carry(header)

    type Segment = Segment.T
    object Segment extends Newtype[String, Pure]:
      private[registry] def of(segment: String): Segment = carry(segment)

    type Name = Name.T
    object Name extends Newtype[String, Pure]

    type Description = Description.T
    object Description extends Newtype[String, Pure]

    type Arguments = Arguments.T
    object Arguments extends Newtype[String, Pure]:
      private[registry] def of(json: String): Arguments = carry(json)

    type Reply = Reply.T
    object Reply extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Unanswered

    def outcome: Outcome = this match
      case Unanswered => Outcome.Fault

  def permitted(tools: Vector[Tool], authorizer: Authorizer, principal: Principal): Vector[Tool] =
    val held = authorizer.permissions(principal)
    tools.filter(tool => held.contains(tool.permission))
