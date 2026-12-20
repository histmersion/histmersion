package com.histmersion
package operations.registry

import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Surface,
  Surfaces
}
import api.kernel.problem.Problem as WireProblem
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector

import munit.FunSuite
import sttp.tapir.EndpointIO
import sttp.tapir.model.ServerRequest

import scala.caps.SharedCapability

final class RegistrySuite extends FunSuite, SharedCapability:
  private val catalogue = new Catalogue[Probe]:
    def operations: Vector[Catalogue.Declared[Probe, ?, ?]] =
      Vector(declare(Probe.Everywhere), declare(Probe.McpOnly))

    def operation[I, O](declared: Probe[I, O]): Operation[I, O] = declared match
      case Probe.Everywhere =>
        Operation(
          id = Operation.Id("everywhere"),
          summary = Operation.Summary("offered on every surface"),
          surfaces = Surfaces.All,
          exchange = Exchange.get(Input.empty.at("api", "everywhere"), Output.empty)
        )
      case Probe.McpOnly =>
        Operation(
          id = Operation.Id("mcp_only"),
          summary = Operation.Summary("offered to MCP only"),
          surfaces = Surfaces.Only(NonEmptyVector.one(Surface.Mcp), Rationale("a probe")),
          exchange = Exchange.get(Input.empty.at("api", "mcp-only"), Output.empty)
        )

  private val handlers: Handlers[Probe] = new Handlers[Probe]:
    def answer[I, O](operation: Probe[I, O], input: I, principal: Principal): Either[Problems, O] =
      operation match
        case Probe.Everywhere => Right(())
        case Probe.McpOnly    => Right(())

  private val registry = Registry(
    authentication = new Authentication:
      def principal(request: ServerRequest): Either[Problems, Principal] = Right(Principal.Anonymous)
      def reached(request: ServerRequest): Either[Problems, Unit] = Right(())
    ,
    authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.InstanceRead.name)),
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
    assertEquals(offered.map(_.permission), Vector(Permission.Name("instance.read")))

  test("references retain every declaration and the reason for excluded surfaces"):
    val references = registry.references(catalogue)
    assertEquals(references.map(_.id), catalogue.operations.map(declared => catalogue.operation(declared.declared).id))
    assertEquals(references.flatMap(_.endpoint).size, registry.documented(catalogue).size)
    assertEquals(
      references.map(_.command.words),
      catalogue.operations.map(declared => catalogue.command(declared.declared).words)
    )
    assertEquals(references.map(_.surfaces.offered), Vector(Surface.values.toVector, Vector(Surface.Mcp)))
    assert(
      references.lastOption.exists(_.surfaces == Surfaces.Only(NonEmptyVector.one(Surface.Mcp), Rationale("a probe")))
    )

  test("a caller is offered the tools whose permission it holds, and no other"):
    val tools = registry.tools[Probe](catalogue, Tool.Rendering.json)
    val reader = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.InstanceRead.name))
    val writer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.SettingsWrite.name))
    assertEquals(
      tools.map(_.permission),
      Vector(Permission.Name("instance.read"), Permission.Name("settings.write"))
    )
    assertEquals(Mcp.permitted(tools, reader, Principal.Anonymous).map(_.name), Vector(Operation.Id("everywhere")))
    assertEquals(Mcp.permitted(tools, writer, Principal.Anonymous).map(_.name), Vector(Operation.Id("mcp_only")))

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
