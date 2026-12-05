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
import com.histmersion.kernel.boundary.text.Show.shown
import io.circe.Json
import sttp.model.StatusCode
import sttp.shared.Identity
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.{extractFromRequest, statusCode}

final class Mcp(authentication: Authentication, answers: Answers, inProcess: InProcess):
  def endpoint(tools: Vector[Tool], about: Mcp.About): ServerEndpoint[Any, Identity] =
    val server = McpServer[Identity](name = about.name, version = about.version, originCheck = OriginCheck.disabled)
      .serverSecurityLogicPure(extractFromRequest(request => request), statusCode.and(Operation.json[Error])) {
        request => authentication.principal(request).map(_ => request).left.map(answers.error)
      }
      .addTools(tools.map(served)*)
    SecuredServerHttpTransport[Identity, ServerRequest, (StatusCode, Error), ServerRequest](about.path.toList)
      .serve(server)

  private def served(
      tool: Tool
  ): ServerTool[Json, NoStructuredOutput, Identity, SecuredServerContext[Identity, ServerRequest]] =
    declared(tool.name.shown)
      .description(tool.summary.shown)
      .inputJson(tool.input)
      .handleSecured[ServerRequest] { (arguments, request) =>
        val result = tool.request(request, arguments) match
          case Left(refused)    => refused
          case Right(forwarded) => tool.answer(inProcess.answer(forwarded.request, forwarded.body))
        result match
          case Tool.Result.Answered(text) => ToolResult.text(text)
          case Tool.Result.Refused(text)  => ToolResult.error(text)
      }

object Mcp:
  final case class About(name: String, version: String, path: Vector[String])
