package com.histmersion.operations.registry

import chimp.server.{
  tool as declared,
  McpServer,
  NoStructuredOutput,
  OriginCheck,
  SecuredServerContext,
  ServerTool,
  ToolResult
}
import chimp.server.transport.SecuredServerHttpTransport
import com.histmersion.api.kernel.operation.Operation
import com.histmersion.api.kernel.problem.Error
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.operations.grant.Authorizer
import io.circe.Json
import sttp.model.StatusCode
import sttp.shared.Identity
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.decodefailure.DecodeFailureHandler
import sttp.tapir.{emptyInput, extractFromRequest, statusCode, stringBody, stringJsonBody, stringToPath, EndpointInput}

final class Mcp(
    authentication: Authentication,
    authorizer: Authorizer,
    answers: Answers,
    inProcess: InProcess,
    decodeFailures: DecodeFailureHandler[Identity]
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
    declared(tool.name.shown)
      .description(tool.description)
      .inputJson(tool.input)
      .handleSecured[ServerRequest] { (arguments, request) =>
        val result = tool.request(request, arguments) match
          case Left(refused)    => refused
          case Right(forwarded) => tool.answer(forwarded, inProcess.answer(forwarded.request, forwarded.body))
        result match
          case Tool.Result.Answered(text) => ToolResult.text(text)
          case Tool.Result.Refused(text)  => ToolResult.error(text)
      }

object Mcp:
  final case class About(name: String, version: String, path: Vector[String])

  final private case class Caller(request: ServerRequest, principal: Principal)

  enum Problem extends KernelProblem derives CanEqual:
    case Unanswered

    def outcome: Outcome = this match
      case Unanswered => Outcome.Fault

  def permitted(tools: Vector[Tool], authorizer: Authorizer, principal: Principal): Vector[Tool] =
    val held = authorizer.permissions(principal)
    tools.filter(tool => held.contains(tool.permission))
