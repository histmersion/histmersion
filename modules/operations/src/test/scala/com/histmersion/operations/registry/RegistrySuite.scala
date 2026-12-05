package com.histmersion.operations.registry

import com.histmersion.api.kernel.operation.{Catalogue, Command, Operation, Rationale, Surface, Surfaces}
import com.histmersion.api.kernel.problem.Problem as WireProblem
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.util.nonempty.NonEmptyVector
import munit.FunSuite
import sttp.tapir.model.ServerRequest
import sttp.tapir.{stringToPath, EndpointIO}

final class RegistrySuite extends FunSuite:
  private val catalogue = new Catalogue[Probe]:
    def operations: Vector[Catalogue.Declared[Probe, ?, ?]] =
      Vector(declare(Probe.Everywhere), declare(Probe.McpOnly))

    def operation[I, O](declared: Probe[I, O]): Operation[I, O] = declared match
      case Probe.Everywhere =>
        Operation(
          id = Operation.Id("everywhere"),
          summary = Operation.Summary("offered on every surface"),
          surfaces = Surfaces.All,
          endpoint = Operation.answering.get.in("api" / "everywhere")
        )
      case Probe.McpOnly =>
        Operation(
          id = Operation.Id("mcp_only"),
          summary = Operation.Summary("offered to MCP only"),
          surfaces = Surfaces.Only(NonEmptyVector.one(Surface.Mcp), Rationale("a probe")),
          endpoint = Operation.answering.get.in("api" / "mcp-only")
        )

  private val handlers = new Handlers[Probe]:
    def answer[I, O](operation: Probe[I, O], input: I, principal: Principal): Either[Problems, O] =
      operation match
        case Probe.Everywhere => Right(())
        case Probe.McpOnly    => Right(())

  private val registry = Registry(
    authentication = new Authentication:
      def principal(request: ServerRequest): Either[Problems, Principal] = Right(Principal.Anonymous)
    ,
    answers = new Answers:
      def wire(problem: Problem): WireProblem =
        WireProblem(WireProblem.Group("probe"), WireProblem.Case("probe"), WireProblem.Text("a probe"))
  )

  test("REST serves the operations that offer REST, and no other"):
    val served = registry.rest[Probe](catalogue, handlers).map(_.endpoint.showShort)
    assertEquals(served, Vector("GET /api/everywhere"))

  test("the command line offers the operations that offer it, with the words of their ids"):
    val offered = registry.commands[Probe](catalogue)
    assertEquals(offered.map(_.words), Vector(Vector(Command.Word("everywhere"))))
    assertEquals(offered.map(_.method), Vector(Command.Method.Get))

  test("the documented endpoints are the REST operations as declared, without the server's own inputs"):
    val documented = registry.documented[Probe](catalogue)
    assertEquals(documented.map(_.showShort), Vector("GET /api/everywhere"))
    val security = documented.map(_.securityInput match
      case _: EndpointIO.Empty[?] => "none"
      case _                      => "some")
    assertEquals(security, Vector("none"))
    val servedSecurity = registry
      .rest[Probe](catalogue, handlers)
      .map(_.endpoint.securityInput match
        case _: EndpointIO.Empty[?] => "none"
        case _                      => "some")
    assertEquals(servedSecurity, Vector("some"))
